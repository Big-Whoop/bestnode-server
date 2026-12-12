package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The end of a seat. From the server: the game is over, with its result. From the client: the engine of this
 * seat failed and cannot go on; {@code result} and {@code termination} are then {@code null}, because a
 * client never claims a result.
 *
 * @param gameId the game
 * @param color the side
 * @param result the result, from the server only
 * @param termination how the game ended, from the server only
 * @param reason a human-readable reason
 */
public record End(UUID gameId, Color color, Result result, Termination termination, String reason)
		implements SeatMessage {
}
