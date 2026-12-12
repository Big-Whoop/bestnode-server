package ch.fahsel.bestnode.server.game;

import java.util.Optional;

/** The clients connected at one moment and the engines they reported. */
public interface Lobby {

	/** Whether the client is connected. */
	boolean connected(String client);

	/** The engine of a connected client, if the client reported it. */
	Optional<Player> player(String client, String engine);
}
