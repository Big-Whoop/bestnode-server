package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import java.util.UUID;

/** An engine of a connected client, ready to be given seats in games. Implemented by {@code link}. */
public interface Player {

	/** The client's name from the server's configuration. */
	String client();

	/** The engine as the client reported it. */
	EngineDescription engine();

	/**
	 * Takes one side of a game for this engine. From now on the client's messages for this seat reach
	 * {@link Seat#messages()}; messages for seats it does not hold are ignored.
	 */
	Seat seat(UUID gameId, Color color);

	/**
	 * How the entrant appears in PGN and in messages to the opponent: {@code <client> (<engine id name>)}, the
	 * engine's configured name when it reported no {@code id name}.
	 */
	default String displayName() {
		String idName = engine().idName();
		return client() + " (" + (idName == null || idName.isBlank() ? engine().name() : idName) + ")";
	}
}
