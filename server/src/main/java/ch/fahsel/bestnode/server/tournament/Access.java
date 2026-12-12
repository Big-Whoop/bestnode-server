package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Who may enter a tournament. */
public enum Access {

	/** Every known client. */
	@JsonProperty("open")
	OPEN,

	/** Only the clients named in the settings. */
	@JsonProperty("closed")
	CLOSED
}
