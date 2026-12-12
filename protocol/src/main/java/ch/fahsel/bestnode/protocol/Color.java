package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;

/** A side of a game. */
public enum Color {

	@JsonProperty("white")
	WHITE,

	@JsonProperty("black")
	BLACK;

	/** The other side. */
	public Color opponent() {
		return this == WHITE ? BLACK : WHITE;
	}
}
