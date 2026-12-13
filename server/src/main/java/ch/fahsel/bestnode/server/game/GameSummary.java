package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;
import java.util.UUID;

/**
 * A stored game without its moves.
 *
 * @param header what the game was
 * @param result the result, or {@code null} for an interrupted part that does not count (F06)
 * @param termination how it ended
 * @param endedAt when it ended
 * @param moves the number of moves played
 * @param continuedBy the stored replacement game that continues this interrupted part, else {@code null}
 * @param reason why it ended, in words, if known (stored since F06)
 * @param load the most engines that searched at once on each side's machine while it ran (F20), unknown before F20
 */
public record GameSummary(GameHeader header, Result result, Termination termination, Instant endedAt, int moves,
		UUID continuedBy, String reason, MachineLoad load) {

	public GameSummary {
		load = load == null ? MachineLoad.UNKNOWN : load;
	}

	public GameSummary(GameHeader header, Result result, Termination termination, Instant endedAt, int moves,
			UUID continuedBy, String reason) {
		this(header, result, termination, endedAt, moves, continuedBy, reason, null);
	}

	/** A summary of a game that no other continues. */
	public GameSummary(GameHeader header, Result result, Termination termination, Instant endedAt, int moves) {
		this(header, result, termination, endedAt, moves, null, null);
	}

	/** A summary without the reason in words. */
	public GameSummary(GameHeader header, Result result, Termination termination, Instant endedAt, int moves,
			UUID continuedBy) {
		this(header, result, termination, endedAt, moves, continuedBy, null);
	}
}
