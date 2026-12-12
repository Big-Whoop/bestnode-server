package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

/** How a game ended, as in the PGN {@code Termination} tag. */
public enum Termination {

	@JsonProperty("normal")
	NORMAL("normal"),

	@JsonProperty("time forfeit")
	TIME_FORFEIT("time forfeit"),

	@JsonProperty("rules infraction")
	RULES_INFRACTION("rules infraction"),

	@JsonProperty("abandoned")
	ABANDONED("abandoned");

	private final String pgn;

	Termination(String pgn) {
		this.pgn = pgn;
	}

	/** The value as PGN writes it. */
	public String pgn() {
		return pgn;
	}
}
