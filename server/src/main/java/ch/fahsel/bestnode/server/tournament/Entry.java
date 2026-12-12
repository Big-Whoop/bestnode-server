package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * An engine of a client entered in a tournament (ADR 0019).
 *
 * @param client the client's name
 * @param engine the engine's name in the client's configuration; {@code null} for an entry made before F09 that
 *        has not been bound to an engine yet
 * @param engineIdName the engine's {@code id name} when it entered, or {@code null}
 * @param number the order of entry, from 1; it decides the Berger number
 * @param status active or withdrawn
 * @param withdrawnReason why it was withdrawn, or {@code null}
 * @param withdrawnAt when, or {@code null}
 * @param enteredAt when it entered
 */
public record Entry(String client, String engine, String engineIdName, int number, Status status, String withdrawnReason,
		Instant withdrawnAt, Instant enteredAt) {

	/**
	 * The entrant: {@code <client>/<engine>}, or the client alone for an entry not bound to an engine. Pairings
	 * name their sides by it.
	 */
	public String id() {
		return id(client, engine);
	}

	static String id(String client, String engine) {
		return engine == null ? client : client + "/" + engine;
	}

	boolean active() {
		return status == Status.ACTIVE;
	}

	Entry withdrawn(String reason, Instant at) {
		return new Entry(client, engine, engineIdName, number, Status.WITHDRAWN, reason, at, enteredAt);
	}

	Entry bound(String boundEngine) {
		return new Entry(client, boundEngine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt);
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
