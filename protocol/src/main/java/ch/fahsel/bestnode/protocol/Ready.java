package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The engine for this seat passed its handshake and {@code ucinewgame}; its clock may start.
 *
 * @param gameId the game
 * @param color the side
 */
public record Ready(UUID gameId, Color color) implements SeatMessage {
}
