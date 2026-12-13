package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Arrays;
import java.util.Optional;

/** The rules a game is played under (since 0.8, F14). */
public enum Variant {

	/** Standard chess. */
	@JsonProperty("standard")
	STANDARD("standard"),

	/**
	 * Chess960: the back rank is one of 960 arrangements and castling follows the Chess960 rules. Castling rights
	 * in a FEN are X-FEN or Shredder-FEN, and a castle is written as the king moving onto its own rook.
	 */
	@JsonProperty("chess960")
	CHESS960("chess960");

	/** The protocol minor version that brought variants: an older client plays every game as standard. */
	public static final int SINCE_MINOR = 8;

	private final String value;

	Variant(String value) {
		this.value = value;
	}

	/** The value as it is written in JSON and stored. */
	public String value() {
		return value;
	}

	/** The variant written as {@code value}, if any. */
	public static Optional<Variant> of(String value) {
		return Arrays.stream(values()).filter(variant -> variant.value.equals(value)).findFirst();
	}

	/** {@code variant}, or standard for {@code null}: a message or record from before 0.8 is standard. */
	public static Variant orStandard(Variant variant) {
		return variant == null ? STANDARD : variant;
	}
}
