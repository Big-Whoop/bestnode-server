package ch.fahsel.bestnode.server.game;

import java.util.function.Consumer;
import reactor.core.publisher.Flux;

/**
 * How a game follows its tournament's pause (F24).
 *
 * @param frozen whether the tournament is paused after current moves, each time it changes; the game is held once
 *        the move under way is made, and goes on when this turns false
 * @param heldChanged told {@code true} when the game becomes held and {@code false} when it goes on
 * @param restored the game as it was written when a restart found it held, to continue as the same game, or
 *        {@code null} for a new game
 */
public record Pausing(Flux<Boolean> frozen, Consumer<Boolean> heldChanged, RunningGame restored) {

	/** A game that is never paused. */
	public static final Pausing NONE = new Pausing(Flux.empty(), held -> {
	}, null);
}
