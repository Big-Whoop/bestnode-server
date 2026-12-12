package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The engine's move.
 *
 * @param gameId the game
 * @param color the side that moves
 * @param move the move in UCI notation
 * @param engineTimeMs measured by the client from writing {@code go} to reading {@code bestmove}
 */
public record BestMove(UUID gameId, Color color, String move, long engineTimeMs) implements SeatMessage {
}
