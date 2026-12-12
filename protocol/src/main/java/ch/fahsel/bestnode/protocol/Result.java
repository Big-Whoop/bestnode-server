package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

/** The result of a game, as in PGN. */
public enum Result {

	@JsonProperty("1-0")
	WHITE_WINS("1-0"),

	@JsonProperty("0-1")
	BLACK_WINS("0-1"),

	@JsonProperty("1/2-1/2")
	DRAW("1/2-1/2");

	private final String pgn;

	Result(String pgn) {
		this.pgn = pgn;
	}

	/** The result as PGN writes it. */
	public String pgn() {
		return pgn;
	}

	/** The result when {@code winner} wins. */
	public static Result winner(Color winner) {
		return winner == Color.WHITE ? WHITE_WINS : BLACK_WINS;
	}
}
