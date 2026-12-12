package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

/** A player for tests; its seats come from a function. */
record TestPlayer(String client, EngineDescription engine, BiFunction<UUID, Color, Seat> seats) implements Player {

	TestPlayer(String client, String engine) {
		this(client, new EngineDescription(engine, engine + " 1.0", "tests", List.of()), (game, color) -> {
			throw new UnsupportedOperationException("no seats for this test player");
		});
	}

	@Override
	public Seat seat(UUID gameId, Color color) {
		return seats.apply(gameId, color);
	}
}
