package ch.fahsel.bestnode.server.game;

import java.util.Set;
import reactor.core.publisher.Flux;

/** Who is connected. Implemented by {@code link}, so that {@code game} does not depend on it. */
public interface PlayerDirectory {

	/** The current lobby first, then a new one on every change. */
	Flux<Lobby> lobby();

	/** The clients configured with a token; others may sign in by name if the server is open. */
	Set<String> configuredClients();
}
