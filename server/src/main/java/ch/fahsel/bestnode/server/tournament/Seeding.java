package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** How a Swiss or knockout orders its entries at the start (F36): seed 1 is the top. */
public enum Seeding {

	/** By the setups' ratings in the ranking of the tournament's variant (F18); unrated setups after, at random. */
	@JsonProperty("ranking")
	RANKING,

	/** One random order. */
	@JsonProperty("random")
	RANDOM,

	/** The order of the slots, then open slots and engines that joined by themselves in the order they entered. */
	@JsonProperty("slots")
	SLOTS
}
