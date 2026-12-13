package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What a tournament's start positions are numbered by (F19): every source of positions, start FENs, Chess960
 * positions and an opening book, gives position number p its position.
 */
public enum PositionsPer {

	/** p is the round: every board of a round starts from the same position, as before F19. */
	@JsonProperty("round")
	ROUND,

	/**
	 * p numbers the encounters, the games of one pairing, in playing order without byes: each pairing has its own
	 * position.
	 */
	@JsonProperty("encounter")
	ENCOUNTER;

	/** The value of settings without one: per round. */
	static PositionsPer orRound(PositionsPer value) {
		return value == null ? ROUND : value;
	}
}
