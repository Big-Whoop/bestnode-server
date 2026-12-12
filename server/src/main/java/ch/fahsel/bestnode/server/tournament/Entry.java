package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * A client entered in a tournament with its one engine.
 *
 * @param client the client's name
 * @param engineIdName the engine's {@code id name} when it entered, or {@code null}
 * @param number the order of entry, from 1; it decides the Berger number
 * @param status active or withdrawn
 * @param withdrawnReason why it was withdrawn, or {@code null}
 * @param withdrawnAt when, or {@code null}
 * @param enteredAt when it entered
 */
public record Entry(String client, String engineIdName, int number, Status status, String withdrawnReason,
		Instant withdrawnAt, Instant enteredAt) {

	boolean active() {
		return status == Status.ACTIVE;
	}

	Entry withdrawn(String reason, Instant at) {
		return new Entry(client, engineIdName, number, Status.WITHDRAWN, reason, at, enteredAt);
	}

	/** Whether the entry still plays. */
	public enum Status {

		@JsonProperty("active")
		ACTIVE("active"),

		@JsonProperty("withdrawn")
		WITHDRAWN("withdrawn");

		private final String value;

		Status(String value) {
			this.value = value;
		}

		/** The value in JSON and in the database. */
		public String value() {
			return value;
		}

		static Status of(String value) {
			return value.equals(ACTIVE.value) ? ACTIVE : WITHDRAWN;
		}
	}
}
