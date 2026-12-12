package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * An engine's evaluation from the view of the side to move: either centipawns or mate in moves.
 *
 * @param cp centipawns, or {@code null}
 * @param mate moves to mate (negative: being mated), or {@code null}
 * @param bound whether the score is only a bound, or {@code null}
 * @param wdl the chances to win, draw and lose, or {@code null} (since 0.4)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Score(Integer cp, Integer mate, Bound bound, Wdl wdl) {

	/** A score without win, draw and loss chances. */
	public Score(Integer cp, Integer mate, Bound bound) {
		this(cp, mate, bound, null);
	}

	/** A score that is only a bound. */
	public enum Bound {

		@JsonProperty("lower")
		LOWER,

		@JsonProperty("upper")
		UPPER
	}
}
