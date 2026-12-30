package ch.fahsel.bestnode.server.game;

import java.time.Instant;
import reactor.core.publisher.Mono;

/**
 * Where a game is written as it is played (F06), so that a restart or a crash leaves its position to continue
 * from. Writing never fails a game: a failed write is logged.
 */
public interface GameJournal {

	/** Writes nothing, for games that need no journal. */
	GameJournal NONE = new GameJournal() {

		@Override
		public Mono<Void> started(GameSetup setup, Instant startedAt) {
			return Mono.empty();
		}

		@Override
		public Mono<Void> moved(GameSetup setup, GameEvent.MoveMade made) {
			return Mono.empty();
		}
	};

	/** The game started. */
	Mono<Void> started(GameSetup setup, Instant startedAt);

	/** A move was played; {@code made} has the position and both clocks after it. */
	Mono<Void> moved(GameSetup setup, GameEvent.MoveMade made);

	/** The game's first clock started at {@code at}. */
	default Mono<Void> playStarted(GameSetup setup, Instant at) {
		return Mono.empty();
	}

	/**
	 * A pause held the game since {@code since}, after {@code moves} moves (F24). Emits whether the game is written
	 * whole, so that it outlasts a stop of the server (F53).
	 */
	default Mono<Boolean> held(GameSetup setup, Instant since, int moves) {
		return Mono.just(true);
	}

	/** The held game went on after {@code pause} (F24). */
	default Mono<Void> resumed(GameSetup setup, GamePause pause) {
		return Mono.empty();
	}
}
