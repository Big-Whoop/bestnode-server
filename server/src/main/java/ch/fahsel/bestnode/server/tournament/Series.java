package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * A recurring tournament (F34, ADR 0052): a template and a rule. The server opens each occurrence as an ordinary
 * tournament {@code opensBeforeMinutes} before its due time and starts it then.
 *
 * @param id the series
 * @param ownerId the user who created it, who owns its occurrences; {@code null} in yolo mode
 * @param owner the owner's username, or {@code null}
 * @param name the name, from which each occurrence is named with its date
 * @param settings the template: the settings of each occurrence, without a start time
 * @param rule when it has occurrences
 * @param opensBeforeMinutes how long before its start an occurrence opens for entries
 * @param lateStartMinutes how long after its due time an occurrence may still start
 * @param waitForPrevious whether an occurrence waits for the previous one to end (admins' series; F33 lets admins
 *        run several at once)
 * @param state active, paused or ended
 * @param after due times at or before this instant never open: the series' creation, or its last resume
 * @param createdAt when it was created
 * @param changedAt when it was last changed
 */
public record Series(UUID id, UUID ownerId, String owner, String name, TournamentSettings settings, SeriesRule rule,
		int opensBeforeMinutes, int lateStartMinutes, boolean waitForPrevious, State state, Instant after,
		Instant createdAt, Instant changedAt) {

	/** Where a series stands. */
	public enum State {

		@com.fasterxml.jackson.annotation.JsonProperty("active")
		ACTIVE,

		@com.fasterxml.jackson.annotation.JsonProperty("paused")
		PAUSED,

		@com.fasterxml.jackson.annotation.JsonProperty("ended")
		ENDED;

		/** The value in JSON and in the database. */
		public String value() {
			return name().toLowerCase(java.util.Locale.ROOT);
		}

		static State of(String value) {
			return valueOf(value.toUpperCase(java.util.Locale.ROOT));
		}
	}

	Series withState(State newState, Instant newAfter, Instant at) {
		return new Series(id, ownerId, owner, name, settings, rule, opensBeforeMinutes, lateStartMinutes, waitForPrevious,
				newState, newAfter, createdAt, at);
	}

	Series changed(String newName, TournamentSettings newSettings, SeriesRule newRule, int opensBefore, int lateStart,
			boolean waits, Instant at) {
		return new Series(id, ownerId, owner, newName, newSettings, newRule, opensBefore, lateStart, waits, state, after,
				createdAt, at);
	}
}
