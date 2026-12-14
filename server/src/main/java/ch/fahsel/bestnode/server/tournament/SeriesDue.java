package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * What became of one due time of a series (F34): skipped by its owner, opened as a tournament, or missed because it
 * could not open in time. Stored before or with the occurrence, so that no due time opens twice.
 *
 * @param seriesId the series
 * @param due the due time
 * @param state what became of it
 * @param tournamentId the occurrence it opened, or {@code null}
 */
public record SeriesDue(UUID seriesId, Instant due, State state, UUID tournamentId) {

	/** What became of a due time. */
	public enum State {

		@JsonProperty("skipped")
		SKIPPED,

		@JsonProperty("opened")
		OPENED,

		@JsonProperty("missed")
		MISSED;

		/** The value in JSON and in the database. */
		public String value() {
			return name().toLowerCase(Locale.ROOT);
		}

		static State of(String value) {
			return valueOf(value.toUpperCase(Locale.ROOT));
		}
	}
}
