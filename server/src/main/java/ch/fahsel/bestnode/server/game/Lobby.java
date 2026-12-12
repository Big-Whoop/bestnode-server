package ch.fahsel.bestnode.server.game;

import java.util.Optional;
import java.util.Set;

/** The clients connected at one moment and the engine each reported. */
public interface Lobby {

	/** The names of the connected clients. */
	Set<String> clients();

	/** Whether the client is connected. */
	default boolean connected(String client) {
		return clients().contains(client);
	}

	/** The engine of a connected client, once the client has reported it; a client plays one engine (F04). */
	Optional<Player> player(String client);
}
