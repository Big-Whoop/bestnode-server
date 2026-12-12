package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The engine is to stop searching; its {@code bestmove} is no longer wanted.
 *
 * @param gameId the game
 * @param color the side
 */
public record Stop(UUID gameId, Color color) implements SeatMessage {
}
