package ch.fahsel.bestnode.server.game;

import reactor.core.publisher.Mono;

/**
 * What a game waits for, besides its engines, before the first {@code go}: the spectators who follow into it
 * from a game that has ended (ADR 0025). Owned by {@code game} so that it does not depend on {@code live}.
 */
@FunctionalInterface
public interface StartGate {

	/** A gate that never holds a game. */
	StartGate NONE = setup -> Mono.empty();

	/** Completes when the game may start, at the latest after the gate's own limit; it never fails. */
	Mono<Void> open(GameSetup setup);
}
