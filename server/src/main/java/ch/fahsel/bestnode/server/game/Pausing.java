package ch.fahsel.bestnode.server.game;

import java.util.function.Consumer;
import reactor.core.publisher.Flux;

/**
 * How a game follows its tournament's pause (F24).
 *
 * @param holding whether the game is to be held, each time it changes: held once the move under way is made, it goes
 *        on when this turns to one of the others
 * @param heldChanged told once the game is held, with whether it is written so, and when it goes on
 * @param restored the game as it was written when a restart found it held, to continue as the same game, or
 *        {@code null} for a new game
 */
public record Pausing(Flux<Holding> holding, Consumer<Held> heldChanged, RunningGame restored) {

	/** A game that is never paused. */
	public static final Pausing NONE = new Pausing(Flux.empty(), held -> {
	}, null);
}
