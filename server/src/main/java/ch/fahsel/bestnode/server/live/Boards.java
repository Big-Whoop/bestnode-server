package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.AnalysisLine;
import ch.fahsel.bestnode.server.game.Competitor;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.MachineLoad;
import ch.fahsel.bestnode.server.live.BoardView.BoardEnd;
import ch.fahsel.bestnode.server.live.BoardView.BoardLine;
import ch.fahsel.bestnode.server.live.BoardView.BoardOpening;
import ch.fahsel.bestnode.server.live.BoardView.BoardSide;
import ch.fahsel.bestnode.server.live.BoardView.BoardState;
import ch.fahsel.bestnode.server.tournament.Standings;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import ch.fahsel.bestnode.server.tournament.TournamentEvent;
import ch.fahsel.bestnode.server.tournament.TournamentEvents;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * The running games as mini boards for the live boards (F26, ADR 0040): the view of every game, built from
 * {@link GameEvents} and the tournaments' standings, and each spectator's stream of them. A spectator gets a
 * {@code snapshot}, then a {@code board} for each change and a {@code removed} when a game leaves; analysis at most
 * once per {@code board-interval} per game, and of a slow spectator only the newest view of each game is kept.
 */
@Component
public class Boards implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(Boards.class);

	/** The lines a board shows: ranks 1 to 3. */
	static final int LINES = 3;

	static final String BOARD = "board";

	static final String REMOVED = "removed";

	private final GameEvents games;

	private final TournamentEvents tournamentEvents;

	private final TournamentDirector director;

	private final LiveProperties properties;

	private final Map<UUID, Board> boards = new ConcurrentHashMap<>();

	/** Per tournament its entries' standings by entrant, from its last {@code standings} or its view. */
	private final Map<UUID, Map<String, Standings.Standing>> standings = new ConcurrentHashMap<>();

	private final Sinks.Many<Change> changes = Sinks.many().multicast().directBestEffort();

	private Disposable running;

	public Boards(GameEvents games, TournamentEvents tournamentEvents, TournamentDirector director,
			LiveProperties properties) {
		this.games = games;
		this.tournamentEvents = tournamentEvents;
		this.director = director;
		this.properties = properties;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = follow().subscribe(id -> LOG.debug("Game {} left the live boards", id),
					error -> LOG.error("Live boards stopped: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	@Override
	public int getPhase() {
		// with the live games: before the games start, so that every game is seen from its start
		return DEFAULT_PHASE - 1;
	}

	/**
	 * Applies the games' events and the tournaments' standings; emits the id of each finished game when it leaves,
	 * after the retention of the live games.
	 */
	Flux<UUID> follow() {
		Flux<UUID> fromGames = games.events().publish(shared -> Flux.merge(
				shared.doOnNext(this::apply)
					.ofType(GameEvent.GameEnded.class)
					.flatMap(ended -> Mono.delay(properties.finishedRetention())
						.doOnNext(tick -> remove(ended.gameId()))
						.thenReturn(ended.gameId()), Integer.MAX_VALUE),
				// a tournament whose standings were not told since the start: from its view
				shared.ofType(GameEvent.GameStarted.class)
					.map(started -> Optional.ofNullable(started.header().tournamentId()))
					.flatMap(Mono::justOrEmpty)
					.filter(tournament -> !standings.containsKey(tournament))
					.flatMap(tournament -> Mono.defer(() -> director.view(tournament))
						.doOnNext(view -> standings(tournament, view.standings()))
						.onErrorResume(error -> {
							LOG.debug("No standings of tournament {} for its boards: {}", tournament, error.getMessage());
							return Mono.empty();
						})
						.then(Mono.<UUID>empty()), Integer.MAX_VALUE)));
		Flux<UUID> fromTournaments = tournamentEvents.events()
			.filter(event -> TournamentEvent.STANDINGS.equals(event.type()) && event.data() instanceof Standings)
			.doOnNext(event -> standings(event.tournamentId(), (Standings) event.data()))
			.thenMany(Flux.empty());
		return Flux.merge(fromGames, fromTournaments);
	}

	/** The spectator's events, for the games of {@code tournament} or of all, among those {@code visible} says. */
	Flux<LiveEvent> events(UUID tournament, Function<UUID, Mono<Boolean>> visible) {
		return Flux.defer(() -> {
			// what the spectator may see, asked once per tournament
			Map<Optional<UUID>, Mono<Boolean>> seen = new ConcurrentHashMap<>();
			Function<UUID, Mono<Boolean>> sees = id -> seen.computeIfAbsent(Optional.ofNullable(id),
					key -> visible.apply(id).onErrorReturn(false).cache());
			// the changes wait until the snapshot has gone out, so that it comes first
			Sinks.Empty<Void> sent = Sinks.empty();
			Flux<LiveEvent> live = changes.asFlux()
				.filter(change -> tournament == null || tournament.equals(change.tournamentId()))
				.groupBy(Change::gameId)
				.flatMap(game -> game.takeUntil(Change::removed)
					.publish(shared -> Flux.merge(shared.filter(change -> !change.analysis()),
							shared.filter(Change::analysis).sample(properties.boardInterval())))
					.filterWhen(change -> sees.apply(change.tournamentId()))
					.concatMap(change -> sent.asMono().then(Mono.fromSupplier(() -> event(change))).flatMap(Mono::justOrEmpty))
					// a slow spectator gets the newest view of the game, never a queue of them
					.onBackpressureLatest(), Integer.MAX_VALUE, 1);
			// taken when subscribed, after the changes are listened to
			Flux<LiveEvent> snapshot = Flux.defer(() -> Flux.fromIterable(List.copyOf(boards.values())))
				.filter(board -> tournament == null || tournament.equals(board.header.tournamentId()))
				.filterWhen(board -> sees.apply(board.header.tournamentId()))
				.map(this::view)
				.sort(Comparator.comparing(BoardView::startedAt))
				.collectList()
				.map(views -> new LiveEvent(LiveEvent.SNAPSHOT, 0, new Snapshot(views)))
				.flux()
				.doOnComplete(sent::tryEmitEmpty);
			// The changes are listened to before the snapshot is taken; one that the snapshot already shows is sent
			// again, harmlessly, because each event carries the whole board, and one of a game that left meanwhile
			// is its removal or nothing.
			return Flux.merge(1, live, snapshot);
		});
	}

	/** The view of every running game in a tournament or in all, for tests and the snapshot. */
	List<BoardView> views(UUID tournament) {
		return boards.values()
			.stream()
			.filter(board -> tournament == null || tournament.equals(board.header.tournamentId()))
			.map(this::view)
			.toList();
	}

	private Optional<LiveEvent> event(Change change) {
		if (change.removed()) {
			return Optional.of(new LiveEvent(REMOVED, 0, new Removed(change.gameId())));
		}
		return Optional.ofNullable(boards.get(change.gameId())).map(board -> new LiveEvent(BOARD, 0, view(board)));
	}

	private void apply(GameEvent event) {
		if (event instanceof GameEvent.GameStarted started) {
			boards.put(started.gameId(), new Board(started.header()));
			emit(new Change(started.gameId(), started.header().tournamentId(), false, false));
			return;
		}
		Board board = boards.get(event.gameId());
		if (board == null) {
			return;
		}
		Kind kind = board.apply(event);
		if (kind != Kind.NONE) {
			emit(new Change(event.gameId(), board.header.tournamentId(), kind == Kind.ANALYSIS, false));
		}
	}

	/** Under the lock of {@link #emit}, so that no change of a game follows its removal. */
	private synchronized void remove(UUID gameId) {
		Board board = boards.remove(gameId);
		if (board != null) {
			emit(new Change(gameId, board.header.tournamentId(), false, true));
			UUID tournament = board.header.tournamentId();
			if (tournament != null && boards.values().stream().noneMatch(other -> tournament.equals(other.header.tournamentId()))) {
				// told again by its view when its next game starts
				standings.remove(tournament);
			}
		}
	}

	/** Takes a tournament's standings while one of its games runs, and tells their boards. */
	synchronized void standings(UUID tournament, Standings changed) {
		if (changed == null || boards.values().stream().noneMatch(board -> tournament.equals(board.header.tournamentId()))) {
			return;
		}
		standings.put(tournament, changed.standings()
			.stream()
			.collect(Collectors.toMap(Standings.Standing::entrant, standing -> standing, (first, second) -> first)));
		boards.forEach((id, board) -> {
			if (tournament.equals(board.header.tournamentId())) {
				emit(new Change(id, tournament, false, false));
			}
		});
	}

	/**
	 * Serialized: games, tournaments and timers emit from different threads. A change of a game that already left is
	 * dropped, so that no spectator opens a group for it that its removal would never end.
	 */
	private synchronized void emit(Change change) {
		if (change.removed() || boards.containsKey(change.gameId())) {
			changes.tryEmitNext(change);
		}
	}

	private BoardView view(Board board) {
		Map<String, Standings.Standing> table = board.header.tournamentId() == null ? Map.of()
				: standings.getOrDefault(board.header.tournamentId(), Map.of());
		return board.view(table);
	}

	/** A change of a game's board: its analysis only, or anything else; or the game left. */
	record Change(UUID gameId, UUID tournamentId, boolean analysis, boolean removed) {
	}

	/** The {@code snapshot} event. */
	record Snapshot(List<BoardView> boards) {
	}

	/** The {@code removed} event. */
	record Removed(UUID id) {
	}

	private enum Kind {
		NONE, ANALYSIS, STATE
	}

	/** One running game's board. */
	private static final class Board {

		private final GameHeader header;

		private String fen;

		private String lastMove;

		private int moves;

		private long whiteMs;

		private long blackMs;

		private Color running;

		/** When the clocks had the values above: a view sent later counts the running clock down from here. */
		private Instant clocksAt = Instant.now();

		/** Held by an admin's pause (F24). */
		private boolean held;

		/** Whether the first clock has started; before, while the game waits for its engines and followers, none runs. */
		private boolean playing;

		private Analysis analysis;

		private final Set<Color> away = EnumSet.noneOf(Color.class);

		private MachineLoad load = MachineLoad.UNKNOWN;

		private BoardEnd end;

		Board(GameHeader header) {
			this.header = header;
			this.fen = header.startFen();
			this.whiteMs = header.startMs(Color.WHITE);
			this.blackMs = header.startMs(Color.BLACK);
			this.playing = header.playStartedAt() != null;
			// The first clock starts with PlayStarted: waiting for the engines and the followers is on nobody's clock.
			this.running = playing ? LiveGame.sideToMove(header.startFen()) : null;
		}

		synchronized Kind apply(GameEvent event) {
			switch (event) {
				case GameEvent.MoveMade made -> {
					fen = made.fen();
					lastMove = made.move().uci();
					moves = made.ply();
					whiteMs = made.whiteMs();
					blackMs = made.blackMs();
					// Book moves come before the first clock (F19).
					running = held || !playing ? null : made.color().opponent();
					clocksAt = Instant.now();
					analysis = null;
					return Kind.STATE;
				}
				case GameEvent.InfoReceived received -> {
					if (end != null || received.analysis() == null || received.analysis().color() != running) {
						return Kind.NONE;
					}
					analysis = received.analysis();
					return Kind.ANALYSIS;
				}
				case GameEvent.SeatAway seatAway -> {
					return away.add(seatAway.color()) ? Kind.STATE : Kind.NONE;
				}
				case GameEvent.SeatBack seatBack -> {
					return away.remove(seatBack.color()) ? Kind.STATE : Kind.NONE;
				}
				case GameEvent.LoadChanged changed -> {
					load = changed.now() == null ? MachineLoad.UNKNOWN : changed.now();
					return Kind.STATE;
				}
				case GameEvent.GameHeld gameHeld -> {
					stopClock();
					held = true;
					return Kind.STATE;
				}
				case GameEvent.GameResumed resumed -> {
					held = false;
					running = playing ? LiveGame.sideToMove(fen) : null;
					clocksAt = Instant.now();
					return Kind.STATE;
				}
				case GameEvent.PlayStarted playStarted -> {
					playing = true;
					running = held ? null : LiveGame.sideToMove(fen);
					clocksAt = Instant.now();
					return Kind.STATE;
				}
				case GameEvent.GameEnded ended -> {
					held = false;
					whiteMs = ended.whiteMs();
					blackMs = ended.blackMs();
					running = null;
					analysis = null;
					away.clear();
					end = new BoardEnd(ended.result(), ended.termination(), ended.reason());
					return Kind.STATE;
				}
				default -> {
					return Kind.NONE;
				}
			}
		}

		private void stopClock() {
			long elapsed = Duration.between(clocksAt, Instant.now()).toMillis();
			if (running == Color.WHITE) {
				whiteMs = Math.max(0, whiteMs - elapsed);
			}
			else if (running == Color.BLACK) {
				blackMs = Math.max(0, blackMs - elapsed);
			}
			running = null;
			clocksAt = Instant.now();
		}

		synchronized BoardView view(Map<String, Standings.Standing> table) {
			List<BoardLine> lines = analysis == null ? List.of()
					: analysis.lines()
						.stream()
						.filter(line -> line.rank() <= LINES && !line.pv().isEmpty())
						.sorted(Comparator.comparingInt(AnalysisLine::rank))
						.map(line -> new BoardLine(line.rank(), line.pv().getFirst(), line.score()))
						.toList();
			Score best = lines.isEmpty() ? null : lines.getFirst().score();
			BoardState state = end != null ? BoardState.ENDED : held ? BoardState.PAUSED
					: away.isEmpty() ? BoardState.PLAYING : BoardState.WAITING;
			Instant now = Instant.now();
			long elapsed = Duration.between(clocksAt, now).toMillis();
			long white = running == Color.WHITE ? Math.max(0, whiteMs - elapsed) : whiteMs;
			long black = running == Color.BLACK ? Math.max(0, blackMs - elapsed) : blackMs;
			return new BoardView(header.id(), header.tournamentId(), header.event(), header.round(), header.variant(),
					BoardOpening.of(header.opening()), header.timeControl(), header.blackTimeControl(),
					header.startedAt(),
					side(header.white(), table, load.white()), side(header.black(), table, load.black()), fen, lastMove,
					moves, new Clocks(white, black, running, now), lines, whiteView(best, held ? LiveGame.sideToMove(fen) : running), state,
					end, dfrc(header));
		}

		/** The number pair of a Chess960 game's start position when it is an asymmetric DFRC one (F39). */
		private static String dfrc(GameHeader header) {
			return header.variant() != Variant.CHESS960 ? null
					: Chess960.dfrcNumbers(header.startFen())
						.filter(pair -> !pair.symmetric())
						.map(Chess960.Dfrc::toString)
						.orElse(null);
		}

		private static BoardSide side(Competitor competitor, Map<String, Standings.Standing> table, Integer load) {
			Standings.Standing standing = table.get(competitor.client() + "/" + competitor.engine());
			return new BoardSide(competitor.client(), competitor.engine(), competitor.idName(), competitor.displayName(),
					standing == null ? null : standing.elo(), standing == null ? null : standing.eloError(), load);
		}

		/** A score of the side to move from White's view, without its bound and chances. */
		static Score whiteView(Score score, Color mover) {
			if (score == null || mover == null) {
				return null;
			}
			if (mover == Color.WHITE) {
				return new Score(score.cp(), score.mate(), null);
			}
			return new Score(score.cp() == null ? null : -score.cp(), score.mate() == null ? null : -score.mate(), null);
		}
	}
}
