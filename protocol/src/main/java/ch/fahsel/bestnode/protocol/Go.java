package ch.fahsel.bestnode.protocol;

import java.util.List;
import java.util.UUID;

/**
 * The side is to move: search the position after {@code moves} from the start position of {@code assign}.
 *
 * @param gameId the game
 * @param color the side to move
 * @param moves every move since the start position, in UCI notation
 * @param whiteMs white's remaining time
 * @param blackMs black's remaining time
 * @param whiteIncrementMs white's increment
 * @param blackIncrementMs black's increment
 * @param movesToGo the moves left in the side to move's current stage, this one included, or {@code null} in a stage
 *        that runs to the end of the game (since 0.16, F35)
 * @param moveTimeMs the time for this move with time per move, else {@code null}; the clock fields are then
 *        unused (since 0.16, F35)
 */
public record Go(UUID gameId, Color color, List<String> moves, long whiteMs, long blackMs, long whiteIncrementMs,
		long blackIncrementMs, Integer movesToGo, Long moveTimeMs) implements SeatMessage {

	public Go {
		moves = moves == null ? List.of() : List.copyOf(moves);
	}

	/** A {@code go} with base plus increment, as before 0.16. */
	public Go(UUID gameId, Color color, List<String> moves, long whiteMs, long blackMs, long whiteIncrementMs,
			long blackIncrementMs) {
		this(gameId, color, moves, whiteMs, blackMs, whiteIncrementMs, blackIncrementMs, null, null);
	}
}
