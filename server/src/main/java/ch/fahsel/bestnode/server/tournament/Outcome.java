package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Result;
import com.fasterxml.jackson.annotation.JsonProperty;

/** How a tournament game scored: a game result, or a double forfeit in which neither side scores. */
public enum Outcome {

	@JsonProperty("1-0")
	WHITE_WINS("1-0", 2, 0),

	@JsonProperty("0-1")
	BLACK_WINS("0-1", 0, 2),

	@JsonProperty("1/2-1/2")
	DRAW("1/2-1/2", 1, 1),

	@JsonProperty("0-0")
	BOTH_LOSE("0-0", 0, 0);

	private final String value;

	private final int whiteHalves;

	private final int blackHalves;

	Outcome(String value, int whiteHalves, int blackHalves) {
		this.value = value;
		this.whiteHalves = whiteHalves;
		this.blackHalves = blackHalves;
	}

	/** The value in JSON and in the database. */
	public String value() {
		return value;
	}

	/** White's score in half points. */
	int whiteHalves() {
		return whiteHalves;
	}

	/** Black's score in half points. */
	int blackHalves() {
		return blackHalves;
	}

	static Outcome of(Result result) {
		return switch (result) {
			case WHITE_WINS -> WHITE_WINS;
			case BLACK_WINS -> BLACK_WINS;
			case DRAW -> DRAW;
		};
	}

	static Outcome of(String value) {
		if (value == null) {
			return null;
		}
		for (Outcome outcome : values()) {
			if (outcome.value.equals(value)) {
				return outcome;
			}
		}
		throw new IllegalStateException("unknown outcome in the database: " + value);
	}
}
