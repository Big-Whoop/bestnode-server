package ch.fahsel.bestnode.server.live;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Whether a game is still being played. */
public enum GameStatus {

	@JsonProperty("running")
	RUNNING,

	@JsonProperty("finished")
	FINISHED
}
