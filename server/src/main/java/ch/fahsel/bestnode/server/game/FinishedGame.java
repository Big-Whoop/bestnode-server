package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;
import java.util.List;

/**
 * A game that has ended.
 *
 * @param setup what the game was
 * @param result the result, or {@code null} when the game does not count (neither engine got ready)
 * @param termination how it ended
 * @param reason why, in words
 * @param moves the moves played
 * @param startedAt when the game was assigned
 * @param endedAt when it ended
 * @param assigned whether the seats were assigned; a game that never began is played again
 */
public record FinishedGame(GameSetup setup, Result result, Termination termination, String reason,
		List<PlayedMove> moves, Instant startedAt, Instant endedAt, boolean assigned) {

	public FinishedGame {
		moves = List.copyOf(moves);
	}

	/** Whether the game has a result and is stored. */
	public boolean counted() {
		return result != null;
	}
}
