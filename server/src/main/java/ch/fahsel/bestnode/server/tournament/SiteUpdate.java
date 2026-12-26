package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * A scheduled update of the server and its clients (F27, ADR 0046), as it is stored.
 *
 * @param id the update
 * @param state where it stands
 * @param at T, when the server tells the clients and updates
 * @param serverVersion the server version it installs, or {@code null} when the operator replaces the server
 * @param clientVersion the client version it needs, or {@code null} when clients keep theirs
 * @param by who scheduled it
 * @param createdAt when it was scheduled
 * @param outcome after the start: what happened, such as "done" or why it failed; {@code null} before
 * @param finishedAt when the next start found it, or when it was cancelled; {@code null} before
 * @param earlyAccess whether early access started it for a new release (F28 §7): due at once, no T chosen by an admin
 * @param minimumProtocol the oldest client protocol the new version accepts, such as {@code 0.14}, or {@code null} when
 *        unknown: older clients finish their games before the update (F53)
 */
record SiteUpdate(UUID id, State state, Instant at, String serverVersion, String clientVersion, String by,
		Instant createdAt, String outcome, Instant finishedAt, boolean earlyAccess, String minimumProtocol) {

	/** An update an admin scheduled. */
	SiteUpdate(UUID id, State state, Instant at, String serverVersion, String clientVersion, String by,
			Instant createdAt, String outcome, Instant finishedAt) {
		this(id, state, at, serverVersion, clientVersion, by, createdAt, outcome, finishedAt, false, null);
	}

	SiteUpdate with(State changed, String why, Instant when) {
		return new SiteUpdate(id, changed, at, serverVersion, clientVersion, by, createdAt, why, when, earlyAccess,
				minimumProtocol);
	}

	/** This update at another moment: when it really happens, or is tried again. */
	SiteUpdate at(Instant moment) {
		return new SiteUpdate(id, state, moment, serverVersion, clientVersion, by, createdAt, outcome, finishedAt,
				earlyAccess, minimumProtocol);
	}

	/** Where a scheduled update stands. */
	enum State {

		/** Scheduled for T, or due and waiting for the games to be held. */
		@JsonProperty("scheduled")
		SCHEDULED("scheduled"),

		/** T has come: the clients were told and the server stops for the update. */
		@JsonProperty("updating")
		UPDATING("updating"),

		/** The server started again after the update. */
		@JsonProperty("done")
		DONE("done"),

		/** The update was undone (F28). */
		@JsonProperty("failed")
		FAILED("failed"),

		/** An admin cancelled it before T. */
		@JsonProperty("cancelled")
		CANCELLED("cancelled");

		private final String value;

		State(String value) {
			this.value = value;
		}

		/** The value in JSON and in the database. */
		String value() {
			return value;
		}

		/** The state of a stored value. */
		static State of(String value) {
			for (State state : values()) {
				if (state.value.equals(value)) {
					return state;
				}
			}
			throw new IllegalStateException("unknown update state in the database: " + value);
		}
	}
}
