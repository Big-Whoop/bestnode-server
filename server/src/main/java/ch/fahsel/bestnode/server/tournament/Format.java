package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** How often each pair of entries meets. */
public enum Format {

	/** Once, colours from the Berger table. */
	@JsonProperty("round-robin")
	ROUND_ROBIN(1),

	/** Twice, back to back, with colours swapped in the second game. */
	@JsonProperty("double-round-robin")
	DOUBLE_ROUND_ROBIN(2);

	private final int gamesPerPairing;

	Format(int gamesPerPairing) {
		this.gamesPerPairing = gamesPerPairing;
	}

	/** The games each pairing plays. */
	public int gamesPerPairing() {
		return gamesPerPairing;
	}
}
