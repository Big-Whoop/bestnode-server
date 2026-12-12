package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameHeader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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

	private final GameHeader header;

	private final int subscriberBuffer;

	private final List<MoveView> moves = new ArrayList<>();

	private final Set<Spectator> spectators = new LinkedHashSet<>();

	private long whiteMs;

	private long blackMs;

	private Color running;

	private Analysis analysis;

	private PonderView ponder;

	private GameEnd end;

	private long sequence;

	LiveGame(GameHeader header, int subscriberBuffer) {
		this.header = header;
		this.subscriberBuffer = subscriberBuffer;
		this.whiteMs = header.timeControl().initialMs();
		this.blackMs = header.timeControl().initialMs();
		this.running = sideToMove(header.startFen());
	}

	/** The side to move in a FEN: its second field. */
	static Color sideToMove(String fen) {
		String[] fields = fen.strip().split("\\s+");
		return fields.length > 1 && fields[1].equals("b") ? Color.BLACK : Color.WHITE;
	}

	/** Applies an event of the game and passes it on to the spectators. */
	synchronized void apply(GameEvent event) {
		switch (event) {
			case GameEvent.GameStarted started -> emit(LiveEvent.CLOCKS, clocks());
			case GameEvent.MoveMade made -> {
				MoveView move = MoveView.of(made.ply(), made.color(), made.move(), made.fen());
				moves.add(move.withoutFen());
				whiteMs = made.whiteMs();
				blackMs = made.blackMs();
				running = made.color().opponent();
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
			case GameEvent.GameEnded ended -> {
				whiteMs = ended.whiteMs();
				blackMs = ended.blackMs();
				running = null;
				analysis = null;
				ponder = null;
				end = new GameEnd(ended.result(), ended.termination(), ended.reason(), whiteMs, blackMs, Instant.now());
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
				ponder, end);
	}

	/** The game in the list of games. */
	synchronized GameListEntry entry() {
		return new GameListEntry(header, end == null ? GameStatus.RUNNING : GameStatus.FINISHED, moves.size(),
				running, end);
	}

	GameHeader header() {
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

	private Clocks clocks() {
		return new Clocks(whiteMs, blackMs, running, Instant.now());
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
