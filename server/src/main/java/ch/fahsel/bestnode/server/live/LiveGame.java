package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.Features;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameHeader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.concurrent.Queues;

/**
 * The state of one running game for its spectators, and their streams. A new spectator gets a snapshot and
 * then every later event; both are taken under the same lock as the events are applied, so that nothing is
 * missed or seen twice.
 */
final class LiveGame {

	/** What the game is; it learns when the first clock started. */
	private GameHeader header;

	private final int subscriberBuffer;

	private final List<MoveView> moves = new ArrayList<>();

	private final Set<Spectator> spectators = new LinkedHashSet<>();

	private long whiteMs;

	private long blackMs;

	private long whiteBudgetMs;

	private long blackBudgetMs;

	private Color running;

	private Analysis analysis;

	private PonderView ponder;

	private GameEnd end;

	private final Map<Color, AwayView> away = new EnumMap<>(Color.class);

	private boolean interrupted;

	private LoadView load = LoadView.UNKNOWN;

	/** Since when an admin's pause holds the game (F24), or {@code null}. */
	private Instant heldSince;

	private long sequence;

	/** Each side's processor, threads and hash as its client reported them (F46), to find its setup (F49). */
	private final Map<Color, Features> features = new EnumMap<>(Color.class);

	LiveGame(GameHeader header, int subscriberBuffer) {
		this.header = header;
		this.subscriberBuffer = subscriberBuffer;
		this.whiteMs = header.startMs(Color.WHITE);
		this.blackMs = header.startMs(Color.BLACK);
		// The first clock starts with PlayStarted: waiting for the engines and the followers is on nobody's clock.
		this.running = header.playStartedAt() == null ? null : sideToMove(header.startFen());
	}

	/** The side to move in a FEN: its second field. */
	static Color sideToMove(String fen) {
		String[] fields = fen.strip().split("\\s+");
		return fields.length > 1 && fields[1].equals("b") ? Color.BLACK : Color.WHITE;
	}

	/** Applies an event of the game and passes it on to the spectators. */
	synchronized void apply(GameEvent event) {
		switch (event) {
			case GameEvent.GameStarted started -> {
				if (started.whiteFeatures() != null) {
					features.put(Color.WHITE, started.whiteFeatures());
				}
				if (started.blackFeatures() != null) {
					features.put(Color.BLACK, started.blackFeatures());
				}
				whiteBudgetMs = started.budgetMs();
				blackBudgetMs = started.budgetMs();
				emit(LiveEvent.CLOCKS, clocks());
			}
			case GameEvent.PlayStarted playStarted -> {
				header = header.withPlayStartedAt(playStarted.at());
				running = heldSince == null ? sideToMove() : null;
				emit(LiveEvent.PLAY_STARTED, new PlayStartedView(playStarted.at()));
				emit(LiveEvent.CLOCKS, clocks());
			}
			case GameEvent.MoveMade made -> {
				MoveView move = MoveView.of(made.ply(), made.color(), made.move(), made.fen());
				moves.add(move.withoutFen());
				whiteMs = made.whiteMs();
				blackMs = made.blackMs();
				whiteBudgetMs = made.whiteBudgetMs();
				blackBudgetMs = made.blackBudgetMs();
				// Book moves come before the first clock (F19).
				running = header.playStartedAt() == null ? null : made.color().opponent();
				analysis = null;
				ponder = null;
				emit(LiveEvent.MOVE, move);
				emit(LiveEvent.CLOCKS, clocks());
			}
			case GameEvent.InfoReceived received -> {
				analysis = received.analysis();
				sequence++;
				var pv = new LiveEvent(LiveEvent.PV, sequence, analysis);
				List.copyOf(spectators).forEach(spectator -> spectator.pv(pv));
			}
			case GameEvent.PonderReceived received -> {
				ponder = new PonderView(received.color(), received.ponderMove(), received.ponderSan(),
						received.analysis());
				sequence++;
				var pondering = new LiveEvent(LiveEvent.PONDER, sequence, ponder);
				List.copyOf(spectators).forEach(spectator -> spectator.ponder(pondering));
			}
			case GameEvent.SeatAway seatAway -> {
				var view = new AwayView(seatAway.color(), Instant.now());
				away.put(seatAway.color(), view);
				emit(LiveEvent.AWAY, view);
			}
			case GameEvent.SeatBack seatBack -> {
				away.remove(seatBack.color());
				emit(LiveEvent.BACK, new Back(seatBack.color()));
			}
			case GameEvent.LoadChanged changed -> {
				load = new LoadView(changed.now(), changed.peak());
				emit(LiveEvent.LOAD, load);
			}
			case GameEvent.GameHeld held -> {
				heldSince = held.since();
				running = null;
				ponder = null;
				emit(LiveEvent.HELD, new HeldView(heldSince));
				emit(LiveEvent.CLOCKS, clocks());
			}
			case GameEvent.GameResumed resumed -> {
				heldSince = null;
				running = header.playStartedAt() == null ? null : sideToMove();
				emit(LiveEvent.RESUMED, new HeldView(null));
				emit(LiveEvent.CLOCKS, clocks());
			}
			case GameEvent.GameInterrupted gameInterrupted -> {
				interrupted = true;
				emit(LiveEvent.INTERRUPTED, new Interrupted(gameInterrupted.reason(),
						gameInterrupted.interruption().fen(), gameInterrupted.interruption().by()));
			}
			case GameEvent.GameEnded ended -> {
				whiteMs = ended.whiteMs();
				blackMs = ended.blackMs();
				running = null;
				analysis = null;
				ponder = null;
				away.clear();
				end = new GameEnd(ended.result(), ended.termination(), ended.reason(), whiteMs, blackMs, Instant.now(),
						interrupted ? Boolean.TRUE : null, null);
				emit(LiveEvent.GAME_ENDED, end);
				List<Spectator> all = List.copyOf(spectators);
				spectators.clear();
				all.forEach(Spectator::complete);
			}
		}
	}

	/** The game now. */
	synchronized GameView view() {
		return new GameView(header, end == null ? GameStatus.RUNNING : GameStatus.FINISHED, moves, clocks(), analysis,
				ponder, end, List.copyOf(away.values()), load, heldSince == null ? null : new HeldView(heldSince));
	}

	/** The game in the list of games. */
	synchronized GameListEntry entry() {
		// before the first clock no clock runs, but a side is to move all the same
		Color toMove = end == null && heldSince == null && running == null ? sideToMove() : running;
		return new GameListEntry(header, end == null ? GameStatus.RUNNING : GameStatus.FINISHED, moves.size(),
				toMove, end, load.peak());
	}

	/** A side's processor, threads and hash as its client reported them when the game started, or {@code null}. */
	synchronized Features features(Color color) {
		return features.get(color);
	}

	synchronized GameHeader header() {
		return header;
	}

	/** A snapshot, then the game's events until it ends or the spectator falls too far behind. */
	Flux<LiveEvent> events() {
		return Flux.defer(() -> {
			synchronized (this) {
				var snapshot = new LiveEvent(LiveEvent.SNAPSHOT, sequence, view());
				if (end != null) {
					return Flux.just(snapshot);
				}
				var spectator = new Spectator(subscriberBuffer);
				spectators.add(spectator);
				return Flux.concat(Mono.just(snapshot), spectator.events()).doFinally(signal -> leave(spectator));
			}
		});
	}

	private synchronized void leave(Spectator spectator) {
		spectators.remove(spectator);
	}

	private void emit(String type, Object data) {
		sequence++;
		var event = new LiveEvent(type, sequence, data);
		// A copy: a stream that ends here may leave synchronously, on this thread.
		for (Spectator spectator : List.copyOf(spectators)) {
			if (!spectator.next(event)) {
				spectators.remove(spectator);
			}
		}
	}

	/** The side to move after the moves so far. */
	private Color sideToMove() {
		Color first = sideToMove(header.startFen());
		return moves.size() % 2 == 0 ? first : first.opponent();
	}

	/**
	 * The {@code held} and {@code resumed} events and a game view's {@code held} (F24).
	 *
	 * @param since since when an admin's pause holds the game, or {@code null} once it goes on
	 */
	record HeldView(Instant since) {
	}

	/**
	 * The {@code playStarted} event.
	 *
	 * @param at when the first clock started, which the game's duration counts from
	 */
	record PlayStartedView(Instant at) {
	}

	/** The {@code back} event: the side's client is back. */
	record Back(Color color) {
	}

	/**
	 * The {@code interrupted} event: the game stops where it is and is continued by a replacement game.
	 *
	 * @param reason why, in words
	 * @param fen the position the replacement game starts from
	 * @param by the side whose client did not come back in time, or {@code null} when the server stopped
	 */
	record Interrupted(String reason, String fen, Color by) {
	}

	private Clocks clocks() {
		return new Clocks(whiteMs, blackMs, running, Instant.now(), whiteBudgetMs, blackBudgetMs);
	}

	/**
	 * One spectator's stream: ordered events in a bounded buffer, and the analysis, of which only the newest
	 * is kept for a spectator that reads slowly.
	 */
	private static final class Spectator {

		private final Sinks.Many<LiveEvent> ordered;

		private final Sinks.Many<LiveEvent> pv = Sinks.many().unicast().onBackpressureBuffer();

		private final Sinks.Many<LiveEvent> ponder = Sinks.many().unicast().onBackpressureBuffer();

		Spectator(int buffer) {
			ordered = Sinks.many().unicast().onBackpressureBuffer(Queues.<LiveEvent>get(buffer).get());
		}

		Flux<LiveEvent> events() {
			return Flux.merge(1, ordered.asFlux(), pv.asFlux().onBackpressureLatest(),
					ponder.asFlux().onBackpressureLatest());
		}

		/** Passes on an event; {@code false} when the spectator is too far behind and its stream was ended. */
		boolean next(LiveEvent event) {
			if (ordered.tryEmitNext(event).isSuccess()) {
				return true;
			}
			complete();
			return false;
		}

		void pv(LiveEvent event) {
			pv.tryEmitNext(event);
		}

		void ponder(LiveEvent event) {
			ponder.tryEmitNext(event);
		}

		void complete() {
			ordered.tryEmitComplete();
			pv.tryEmitComplete();
			ponder.tryEmitComplete();
		}
	}
}
