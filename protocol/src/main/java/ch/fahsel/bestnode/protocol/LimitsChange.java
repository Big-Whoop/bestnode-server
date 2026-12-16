package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;

/**
 * A connected client changes its limits (since 0.17, F44, ADR 0060). Answered with {@link LimitsState} when it took
 * effect or became a pending lowering, or with a fresh {@link LimitsImpact} (with {@code refused}) when it would cost
 * more than the owner was shown: the server never ends a game nobody chose to end.
 *
 * @param requestId the client's id for this change
 * @param limits the new limits
 * @param when {@code null} to take effect at once, which only a raise or a lowering that everything committed fits
 *        may; otherwise when a lowering takes effect
 * @param endGames for {@link Lowering.When#NOW}: the running games the owner chose to end
 * @param impact the {@code requestId} of the {@link LimitsImpact} the owner was shown, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LimitsChange(UUID requestId, Limits limits, Lowering.When when, List<UUID> endGames, UUID impact)
		implements Message {

	public LimitsChange {
		endGames = endGames == null ? List.of() : List.copyOf(endGames);
	}
}
