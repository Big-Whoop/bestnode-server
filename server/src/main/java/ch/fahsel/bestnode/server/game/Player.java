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
	 * The processor, threads and hash of the engine as its client reported them (F46), or {@code null} where they are
	 * unknown, as for an engine that is away.
	 */
	default Features features() {
		return null;
	}

	/** The name the engine is shown under (F23): its display name, else its {@code id name}, else its key. */
	default String shownName() {
		return engine().shownName();
	}

	/**
	 * How the entrant appears in PGN and in messages to the opponent: {@code <shown name> (<user>/<client>)}, unique
	 * since shown names are unique per client (F23, ADR 0034).
	 */
	default String label() {
		return shownName() + " (" + client() + ")";
	}

	/**
	 * Whether the seat belongs to an entry that joined its tournament by itself (F21); the client learns it in
	 * {@code assign} and counts the game against its auto-join share (F22).
	 */
	default boolean autoJoined() {
		return false;
	}

	/**
	 * Whether the client knows that a game can have other rules than standard chess: protocol 0.8 or later (F14).
	 * An older client would play a Chess960 game as a standard one.
	 */
	default boolean knowsVariants() {
		return true;
	}

	/**
	 * Whether the client knows stages and time per move: protocol 0.16 or later (F35). An older client plays only base
	 * plus increment.
	 */
	default boolean knowsTimeControls() {
		return true;
	}
}
