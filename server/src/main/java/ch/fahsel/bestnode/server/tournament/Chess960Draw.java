package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Which positions a Chess960 tournament draws at the start when none are listed (F39). */
public enum Chess960Draw {

	/** One of the 959 Chess960 arrangements other than the standard one, both sides alike (F14). */
	@JsonProperty("chess960")
	CHESS960,

	/** White's and Black's arrangements drawn apart, never the same: Double Fischer Random (F39). */
	@JsonProperty("dfrc")
	DFRC
}
