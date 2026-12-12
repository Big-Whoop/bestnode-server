package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;

/**
 * How a game ended, as the {@code gameEnded} event.
 *
 * @param result the result, or {@code null} when the game does not count
 * @param termination how it ended
 * @param reason why, in words, or {@code null} for a stored game
 * @param whiteMs white's remaining time at the end, or {@code null} in the game list
 * @param blackMs black's remaining time at the end, or {@code null} in the game list
 * @param endedAt when it ended
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GameEnd(Result result, Termination termination, String reason, Long whiteMs, Long blackMs,
		Instant endedAt) {
}
