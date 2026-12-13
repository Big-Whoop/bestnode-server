package ch.fahsel.bestnode.server.game;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The adjudication rules of a game (F15, ADR 0027): each is {@code null} when it is off.
 *
 * Each rule's numbers are {@code null} only in a request that left them out, which the tournament settings refuse.
 *
 * @param draw the draw rule
 * @param win the win rule
 * @param maxMoves the move limit: the game is drawn after Black's move with this number
 * @param tablebase the tablebase rule (F16)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Adjudication(DrawRule draw, WinRule win, Integer maxMoves, TablebaseRule tablebase) {

	/** No rule: the game is played to its end. */
	public static final Adjudication NONE = new Adjudication(null, null, null, null);

	/** The rules of F15, without tablebases. */
	public Adjudication(DrawRule draw, WinRule win, Integer maxMoves) {
		this(draw, win, maxMoves, null);
	}

	/** Whether no rule is on. */
	@JsonIgnore
	public boolean none() {
		return draw == null && win == null && maxMoves == null && tablebase == null;
	}

	/** {@code adjudication}, or {@link #NONE} for {@code null}. */
	public static Adjudication orNone(Adjudication adjudication) {
		return adjudication == null ? NONE : adjudication;
	}

	/**
	 * The draw rule: from move {@code fromMove} on, both engines saw the position within ±{@code withinCp} on their
	 * last {@code moves} moves each.
	 *
	 * @param fromMove the first move number at which the rule may end a game
	 * @param moves how many moves of each engine in a row must be level
	 * @param withinCp level means a score from −withinCp to +withinCp
	 * @param quietOnly those moves must also contain no capture and no pawn move
	 */
	public record DrawRule(Integer fromMove, Integer moves, Integer withinCp, Boolean quietOnly) {

		public DrawRule {
			quietOnly = quietOnly != null && quietOnly;
		}
	}

	/**
	 * The win rule: an engine that saw itself {@code atLeastCp} or more behind on its last {@code moves} moves loses,
	 * with {@code bothAgree} only if its opponent saw itself as far ahead on its own last {@code moves} moves.
	 *
	 * @param moves how many moves in a row
	 * @param atLeastCp the margin
	 * @param bothAgree whether the winning engine must agree
	 */
	public record WinRule(Integer moves, Integer atLeastCp, Boolean bothAgree) {

		public WinRule {
			bothAgree = bothAgree != null && bothAgree;
		}
	}

	/**
	 * The tablebase rule (F16, ADR 0028): a position with at most {@code maxPieces} pieces and no castling rights is
	 * decided by the Syzygy WDL tables.
	 *
	 * @param maxPieces the most pieces of a position that is looked up
	 * @param results which verdicts end a game
	 * @param ignore50 whether cursed wins count as wins and blessed losses as losses
	 */
	public record TablebaseRule(Integer maxPieces, Results results, Boolean ignore50) {

		public TablebaseRule {
			results = results == null ? Results.ALL : results;
			ignore50 = ignore50 != null && ignore50;
		}
	}

	/** Which tablebase verdicts end a game. */
	public enum Results {

		/** Wins, losses and draws. */
		@JsonProperty("all")
		ALL,

		/** Wins and losses only: a drawn position plays on. */
		@JsonProperty("decisive")
		DECISIVE,

		/** Draws only: a won position plays on. */
		@JsonProperty("draws")
		DRAWS
	}
}
