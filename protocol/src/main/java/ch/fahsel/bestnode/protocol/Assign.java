package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The server assigns one side of a game to one of the client's engines. The client answers {@code ready}.
 *
 * @param gameId the game
 * @param color the side the engine plays
 * @param engine the engine, by its name in the client's configuration
 * @param startFen the position the game starts from
 * @param timeControl the clock
 * @param opponent the opponent's display name
 */
public record Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl,
		String opponent) implements SeatMessage {
}
