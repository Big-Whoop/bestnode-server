package ch.fahsel.bestnode.server.game;

import java.time.Duration;
import reactor.core.publisher.Mono;

/**
 * What a game waits for, besides its engines, before the first {@code go}: the spectators who follow into it
 * from a game that has ended (ADR 0025). Owned by {@code game} so that it does not depend on {@code live}.
 */
@FunctionalInterface
public interface StartGate {

	/** A gate that never holds a game. */
	StartGate NONE = (setup, maxWait) -> Mono.empty();

	/** Completes when the game may start, at the latest after {@code maxWait}; it never fails. */
	Mono<Void> open(GameSetup setup, Duration maxWait);
}
