package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * A scheduled update of the server (since 0.15, F27, ADR 0046), from the server only. The client answers nothing. A
 * client older than 0.15 is never sent it.
 *
 * @param phase where the update stands for this client
 * @param at the time T of the update; for {@link Phase#CANCELLED} the T that was cancelled
 * @param client the client version the update needs, such as {@code 0.10.0}, or {@code null} when clients keep theirs
 * @param reconnectAt T + 2 minutes: the client does not connect between T and this instant
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Maintenance(Phase phase, Instant at, String client, Instant reconnectAt) implements Message {

	/** The protocol minor version that brought {@code maintenance}. */
	public static final int SINCE_MINOR = 15;

	/** Where a scheduled update stands for the client. */
	public enum Phase {

		/** An update is scheduled at T (or was changed); the client may still get games before it. */
		@JsonProperty("scheduled")
		SCHEDULED,

		/** The client gets no more game before the update and may update now. */
		@JsonProperty("free")
		FREE,

		/** The update starts now: update if {@code client} is newer, then reconnect from {@code reconnectAt}. */
		@JsonProperty("update")
		UPDATE,

		/** The update at {@code at} was cancelled; the client may get games again. */
		@JsonProperty("cancelled")
		CANCELLED
	}
}
