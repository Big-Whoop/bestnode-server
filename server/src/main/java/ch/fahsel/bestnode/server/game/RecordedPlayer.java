package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import java.util.List;
import java.util.UUID;

/**
 * A player as a stored game recorded it: the client's name and the engine's key, {@code id name} and display name, without a
 * connection. It describes a game that a restart interrupted; it cannot take a seat.
 *
 * @param client the client's name
 * @param engine the engine as recorded
 */
record RecordedPlayer(String client, EngineDescription engine) implements Player {

	RecordedPlayer(String client, String engineName, String idName, String displayName) {
		this(client, new EngineDescription(engineName, idName, null, List.of(), null, null, null, displayName, null));
	}

	@Override
	public Seat seat(UUID gameId, Color color) {
		throw new IllegalStateException("a recorded player of an earlier run cannot take a seat");
	}
}
