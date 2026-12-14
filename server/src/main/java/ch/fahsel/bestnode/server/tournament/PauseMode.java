package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** How an admin's pause stops a tournament (F24); {@link #FREEZE} includes {@link #DRAIN}. */
public enum PauseMode {

	/** After running games: no new game is assigned; running games play to their end. */
	@JsonProperty("drain")
	DRAIN("drain"),

	/** After current moves: also no new move once each engine to move has moved; the clocks stand still. */
	@JsonProperty("freeze")
	FREEZE("freeze");

	private final String value;

	PauseMode(String value) {
		this.value = value;
	}

	/** The value in JSON and in the database. */
	public String value() {
		return value;
	}

	/** The mode of a stored value. */
	static PauseMode of(String value) {
		for (PauseMode mode : values()) {
			if (mode.value.equals(value)) {
				return mode;
			}
		}
		throw new IllegalStateException("unknown pause mode in the database: " + value);
	}

	/** The stronger of two modes, either of which may be {@code null} for none. */
	static PauseMode stronger(PauseMode a, PauseMode b) {
		if (a == null) {
			return b;
		}
		if (b == null) {
			return a;
		}
		return a == FREEZE || b == FREEZE ? FREEZE : DRAIN;
	}
}
