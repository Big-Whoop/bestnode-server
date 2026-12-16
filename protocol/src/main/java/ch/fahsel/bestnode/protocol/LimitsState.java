package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * The limits the server works with for this client and a pending lowering (since 0.17, F44, ADR 0060), from the
 * server only: the answer to a {@link LimitsChange} that took effect, and sent again whenever either changes, such as
 * when a pending lowering is done. The client's guard uses {@code current}.
 *
 * @param requestId the {@link LimitsChange} this answers, or {@code null} when the server tells it by itself
 * @param current the limits in force
 * @param lowering the pending lowering, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LimitsState(UUID requestId, Limits current, Lowering lowering) implements Message {
}
