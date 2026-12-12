package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Where a tournament is in its life. */
public enum TournamentStatus {

	@JsonProperty("registering")
	REGISTERING("registering"),

	@JsonProperty("running")
	RUNNING("running"),

	@JsonProperty("finished")
	FINISHED("finished"),

	@JsonProperty("cancelled")
	CANCELLED("cancelled");

	private final String value;

	TournamentStatus(String value) {
		this.value = value;
	}

	/** The value in JSON and in the database. */
	public String value() {
		return value;
	}

	static TournamentStatus of(String value) {
		for (TournamentStatus status : values()) {
			if (status.value.equals(value)) {
				return status;
			}
		}
		throw new IllegalStateException("unknown tournament status in the database: " + value);
	}
}
