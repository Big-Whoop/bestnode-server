package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/**
 * How a game ended, as the {@code gameEnded} event.
 *
 * @param result the result, or {@code null} when the game does not count
 * @param termination how it ended
 * @param reason why, in words, or {@code null} for a game stored before F06
 * @param whiteMs white's remaining time at the end, or {@code null} in the game list
 * @param blackMs black's remaining time at the end, or {@code null} in the game list
 * @param endedAt when it ended
 * @param interrupted {@code true} for a game that was interrupted and is continued by a replacement game (F06),
 *        else {@code null}
 * @param continuedBy the stored replacement game that continues an interrupted one, else {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GameEnd(Result result, Termination termination, String reason, Long whiteMs, Long blackMs,
		Instant endedAt, Boolean interrupted, UUID continuedBy) {

	/** The end of a game that was not interrupted. */
	public GameEnd(Result result, Termination termination, String reason, Long whiteMs, Long blackMs, Instant endedAt) {
		this(result, termination, reason, whiteMs, blackMs, endedAt, null, null);
	}
}
