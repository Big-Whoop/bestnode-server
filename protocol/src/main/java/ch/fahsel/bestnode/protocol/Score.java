package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * An engine's evaluation from the view of the side to move: either centipawns or mate in moves.
 *
 * @param cp centipawns, or {@code null}
 * @param mate moves to mate (negative: being mated), or {@code null}
 * @param bound whether the score is only a bound, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Score(Integer cp, Integer mate, Bound bound) {

	/** A score that is only a bound. */
	public enum Bound {

		@JsonProperty("lower")
		LOWER,

		@JsonProperty("upper")
		UPPER
	}
}
