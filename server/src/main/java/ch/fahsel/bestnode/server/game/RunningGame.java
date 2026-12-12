package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;
import java.util.List;

/**
 * A game as it was last written while it was played (F06): left behind when the server did not stop cleanly.
 *
 * @param setup what the game was, with recorded players
 * @param startedAt when it was assigned
 * @param fen the position after the last written move
 * @param whiteMs white's clock after it
 * @param blackMs black's clock after it
 * @param moves the moves written
 */
public record RunningGame(GameSetup setup, Instant startedAt, String fen, long whiteMs, long blackMs,
		List<PlayedMove> moves) {

	public RunningGame {
		moves = List.copyOf(moves);
	}

	/** The game as interrupted by the server where it was last written, to be continued by a replacement game. */
	public FinishedGame interrupted(String reason, Instant now) {
		return new FinishedGame(setup, null, Termination.ABORTED, reason, moves, startedAt,
				now, true, new Interruption(fen, whiteMs, blackMs, null));
	}
}
