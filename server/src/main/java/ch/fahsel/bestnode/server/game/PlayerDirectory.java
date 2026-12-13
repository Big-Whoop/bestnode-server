package ch.fahsel.bestnode.server.game;

import reactor.core.publisher.Flux;

/** Who is connected. Implemented by {@code link}, so that {@code game} does not depend on it. */
public interface PlayerDirectory {

	/** The current lobby first, then a new one on every change. */
	Flux<Lobby> lobby();
}
