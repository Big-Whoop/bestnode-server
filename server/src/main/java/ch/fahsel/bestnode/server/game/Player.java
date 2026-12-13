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
	 * How the entrant appears in PGN and in messages to the opponent: {@code <client>/<engine> (<id name>)}, without
	 * the parentheses when the engine reported no {@code id name} (ADR 0019).
	 */
	default String displayName() {
		String idName = engine().idName();
		String entrant = client() + "/" + engine().name();
		return idName == null || idName.isBlank() ? entrant : entrant + " (" + idName + ")";
	}

	/**
	 * Whether the client knows that a game can have other rules than standard chess: protocol 0.8 or later (F14).
	 * An older client would play a Chess960 game as a standard one.
	 */
	default boolean knowsVariants() {
		return true;
	}
}
