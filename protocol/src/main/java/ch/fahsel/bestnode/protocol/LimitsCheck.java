package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * What lowering the limits to {@code limits} would cost, asked by a connected client before it changes them (since
 * 0.17, F44, ADR 0060). The server answers with {@link LimitsImpact} under the same {@code requestId} and changes
 * nothing.
 *
 * @param requestId the client's id for this question
 * @param limits the limits its owner saved
 */
public record LimitsCheck(UUID requestId, Limits limits) implements Message {

	/** The protocol minor version that brought changing the limits while connected. */
	public static final int SINCE_MINOR = 17;
}
