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
 */
public record Go(UUID gameId, Color color, List<String> moves, long whiteMs, long blackMs, long whiteIncrementMs,
		long blackIncrementMs) implements SeatMessage {

	public Go {
		moves = moves == null ? List.of() : List.copyOf(moves);
	}
}
