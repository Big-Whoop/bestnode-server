package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The engine's move.
 *
 * @param gameId the game
 * @param color the side that moves
 * @param move the move in UCI notation
 * @param engineTimeMs measured by the client from writing {@code go}, or {@code ponderhit}, to reading
 *        {@code bestmove}
 * @param ponder the move the engine expects in reply, in UCI notation, or {@code null} (since 0.3)
 */
public record BestMove(UUID gameId, Color color, String move, long engineTimeMs, String ponder)
		implements SeatMessage {

	/** A move without a ponder move. */
	public BestMove(UUID gameId, Color color, String move, long engineTimeMs) {
		this(gameId, color, move, engineTimeMs, null);
	}
}
