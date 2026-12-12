package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** When the games of a round may start (F11). */
public enum RoundMode {

	/** A round starts when every game of the round before has ended. */
	@JsonProperty("round-by-round")
	ROUND_BY_ROUND,

	/** A game starts as soon as both engines are free, whatever its round (ADR 0019). */
	@JsonProperty("available-opponents")
	AVAILABLE_OPPONENTS
}
