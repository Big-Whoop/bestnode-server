package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Who meets whom (F17, ADR 0029); how often and how is {@code gamesPerEncounter} and {@code cycles}. */
public enum Format {

	/** Everyone meets everyone, from the Berger table. */
	@JsonProperty("round-robin")
	ROUND_ROBIN,

	/** The challengers meet every engine of the field; the field engines do not meet each other (F17). */
	@JsonProperty("gauntlet")
	GAUNTLET,

	/** Rounds paired by score while the tournament runs, nobody meets twice (F36, ADR 0054). */
	@JsonProperty("swiss")
	SWISS,

	/**
	 * The format before F17 that played two games per encounter. It is still read, from stored settings and from
	 * requests, and {@link TournamentSettings} turns it into {@link #ROUND_ROBIN} with two games per encounter at
	 * once, so it is never written.
	 */
	@JsonProperty("double-round-robin")
	DOUBLE_ROUND_ROBIN
}
