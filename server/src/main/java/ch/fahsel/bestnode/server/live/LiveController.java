package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.GameStore;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.StoredGame;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Games for spectators: the list, one game, its PGN and its live events over SSE. Each shows only the games of the
 * tournaments the viewer may see (F05); one that is not visible is unknown.
 */
@RestController
@RequestMapping("/api/games")
public class LiveController {

	static final int MAX_PAGE_SIZE = 100;

	static final MediaType PGN = MediaType.parseMediaType("application/x-chess-pgn");

	private final LiveGames live;

	private final GameStore store;

	private final LiveProperties properties;

	private final TournamentDirector tournaments;

	private final Followers followers;

	public LiveController(LiveGames live, GameStore store, LiveProperties properties, TournamentDirector tournaments,
			Followers followers) {
		this.live = live;
		this.store = store;
		this.properties = properties;
		this.tournaments = tournaments;
		this.followers = followers;
	}

	/**
	 * Running games, all of them, then one page of the finished ones, each newest first; {@code status}
	 * restricts the list to one of them.
	 */
	@GetMapping
	public Mono<List<GameListEntry>> games(@AuthenticationPrincipal Account account,
			@RequestParam(required = false) String status,
			@RequestParam(required = false) UUID tournament, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"page must not be negative and size between 1 and " + MAX_PAGE_SIZE));
		}
		boolean running = status == null || status.equals("running");
		boolean finished = status == null || status.equals("finished");
		if (!running && !finished) {
			return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "status is running or finished"));
		}
		// admins see every game, also one without a tournament
		Mono<Optional<Set<UUID>>> visibleTournaments = account != null && account.admin() ? Mono.just(Optional.empty())
				: tournaments.visible(account).map(Optional::of);
		return visibleTournaments.flatMap(visibleOrAll -> {
			Set<UUID> visible = visibleOrAll.orElse(null);
			Flux<GameListEntry> runningGames = running ? Flux.defer(() -> Flux.fromIterable(live.running()))
				.map(LiveGame::entry)
				.filter(entry -> visible == null || visible.contains(entry.header().tournamentId()))
				.filter(entry -> tournament == null || tournament.equals(entry.header().tournamentId())) : Flux.empty();
			Flux<GameListEntry> finishedGames = finished
					? store.games(tournament, visible, page, size).map(GameListEntry::of) : Flux.empty();
			return runningGames.concatWith(finishedGames).collectList();
		});
	}

	/**
	 * One page of the running games, newest first, or of the finished ones, newest first, with how many there are in
	 * all: the games page pages through both lists.
	 */
	@GetMapping("/page")
	public Mono<GamePage> page(@AuthenticationPrincipal Account account, @RequestParam String status,
			@RequestParam(required = false) UUID tournament, @RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "20") int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"page must not be negative and size between 1 and " + MAX_PAGE_SIZE));
		}
		if (!status.equals("running") && !status.equals("finished")) {
			return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "status is running or finished"));
		}
		Mono<Optional<Set<UUID>>> visibleTournaments = account != null && account.admin() ? Mono.just(Optional.empty())
				: tournaments.visible(account).map(Optional::of);
		return visibleTournaments.flatMap(visibleOrAll -> {
			Set<UUID> visible = visibleOrAll.orElse(null);
			if (status.equals("running")) {
				return Flux.defer(() -> Flux.fromIterable(live.running()))
					.map(LiveGame::entry)
					.filter(entry -> visible == null || visible.contains(entry.header().tournamentId()))
					.filter(entry -> tournament == null || tournament.equals(entry.header().tournamentId()))
					.collectList()
					.map(all -> new GamePage(all.stream().skip((long) page * size).limit(size).toList(), all.size(),
							page, size));
			}
			return Mono.zip(store.games(tournament, visible, page, size).map(GameListEntry::of).collectList(),
					store.count(tournament, visible))
				.map(both -> new GamePage(both.getT1(), both.getT2(), page, size));
		});
	}

	/**
	 * One page of a list of games.
	 *
	 * @param games the games on the page
	 * @param total how many games the list has on all its pages
	 * @param page the page, 0 first
	 * @param pageSize how many games a full page has
	 */
	public record GamePage(List<GameListEntry> games, long total, int page, int pageSize) {
	}

	/** One game, running or stored, with its moves and their analysis. */
	@GetMapping("/{id}")
	public Mono<ResponseEntity<GameView>> game(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return Mono.defer(() -> live.game(id).map(game -> Mono.just(game.view())).orElseGet(() -> stored(id)))
			.filterWhen(view -> tournaments.canSee(view.header().tournamentId(), account))
			.map(ResponseEntity::ok)
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/**
	 * The game's events: a {@code snapshot}, then {@code move}, {@code clocks}, {@code pv} and
	 * {@code gameEnded} while it runs, with a heartbeat comment. A finished game gets its snapshot and the
	 * stream ends. A {@code viewer}, the random id of a browser tab, is there while it has the stream open, for the
	 * games that wait for their followers (ADR 0025). A game that is neither running nor stored is waited for up to
	 * {@code start-wait}: a page following into a game may ask for it a moment before the game has started.
	 */
	@GetMapping(path = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Mono<ResponseEntity<Flux<ServerSentEvent<Object>>>> events(@AuthenticationPrincipal Account account,
			@PathVariable UUID id, @RequestParam(required = false) UUID viewer) {
		return Mono.defer(() -> live.game(id)
			.map(game -> running(account, id, viewer, game))
			.orElseGet(() -> stored(id).map(Optional::of)
				.defaultIfEmpty(Optional.empty())
				.flatMap(found -> found
					.map(view -> tournaments.canSee(view.header().tournamentId(), account)
						.filter(Boolean::booleanValue)
						.map(visible -> Flux.just(new LiveEvent(LiveEvent.SNAPSHOT, 0, view))))
					.orElseGet(() -> live.started(id, properties.startWait())
						.flatMap(game -> running(account, id, viewer, game))))))
			.map(events -> ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).body(withHeartbeat(events, properties.heartbeat())))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/** The events of a running game, followed by the viewer, when the account may see its tournament. */
	private Mono<Flux<LiveEvent>> running(Account account, UUID id, UUID viewer, LiveGame game) {
		return tournaments.canSee(game.view().header().tournamentId(), account)
			.filter(Boolean::booleanValue)
			.map(visible -> followers.watched(viewer, id, game.events()));
	}

	/** The PGN of a stored game. */
	@GetMapping("/{id}/pgn")
	public Mono<ResponseEntity<String>> pgn(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return store.tournamentOf(id)
			.filterWhen(tournament -> tournaments.canSee(tournament.orElse(null), account))
			.flatMap(visible -> store.pgn(id))
			.map(pgn -> ResponseEntity.ok().contentType(PGN).body(pgn))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/** The events as SSE, with a comment every {@code heartbeat} until they end. */
	static Flux<ServerSentEvent<Object>> withHeartbeat(Flux<LiveEvent> events, Duration heartbeat) {
		Flux<ServerSentEvent<Object>> sse = events.map(event -> ServerSentEvent.builder(event.data())
			.event(event.type())
			.id(Long.toString(event.id()))
			.build());
		// Prefetch 1 throughout, so that demand comes from the connection and a slow spectator's analysis is
		// replaced by the newest in LiveGame instead of piling up here.
		return sse.publish(shared -> Flux.merge(1, shared, Flux.interval(heartbeat)
			.onBackpressureDrop()
			.map(tick -> ServerSentEvent.<Object>builder().comment("heartbeat").build())
			.takeUntilOther(shared.ignoreElements().then(Mono.just(true)))), 1);
	}

	private Mono<GameView> stored(UUID id) {
		return store.game(id).map(LiveController::view);
	}

	static GameView view(StoredGame game) {
		var summary = game.summary();
		long whiteMs = summary.header().startMs(Color.WHITE);
		long blackMs = summary.header().startMs(Color.BLACK);
		Color mover = LiveGame.sideToMove(summary.header().startFen());
		List<MoveView> moves = new ArrayList<>();
		int ply = 0;
		for (PlayedMove move : game.moves()) {
			ply++;
			moves.add(MoveView.of(ply, mover, move, null));
			if (mover == Color.WHITE) {
				whiteMs = move.clockAfterMs();
			}
			else {
				blackMs = move.clockAfterMs();
			}
			mover = mover.opponent();
		}
		// The flag falls for the side to move; its clock after its last move is not what was left.
		if (summary.termination() == Termination.TIME_FORFEIT) {
			if (mover == Color.WHITE) {
				whiteMs = 0;
			}
			else {
				blackMs = 0;
			}
		}
		var clocks = new Clocks(whiteMs, blackMs, null, null);
		// A stored game without a result is an interrupted part (F06).
		var end = new GameEnd(summary.result(), summary.termination(), summary.reason(), whiteMs, blackMs, summary.endedAt(),
				summary.result() == null ? Boolean.TRUE : null, summary.continuedBy());
		return new GameView(summary.header(), GameStatus.FINISHED, moves, clocks, null, null, end, List.of(),
				new LoadView(summary.load(), summary.load()));
	}
}
