package ch.fahsel.bestnode.server.tablebase;

/**
 * The value of a position in a Syzygy WDL table, for the side to move, assuming that the 50-move counter has just
 * been reset.
 */
public enum Wdl {

	/** Lost. */
	LOSS,

	/** Lost, but the 50-move rule saves it: a draw under the rules of chess. */
	BLESSED_LOSS,

	/** Drawn. */
	DRAW,

	/** Won, but the 50-move rule turns it into a draw. */
	CURSED_WIN,

	/** Won. */
	WIN;

	/** The value as Fathom writes it: −2 for a loss up to 2 for a win. */
	static Wdl of(int value) {
		return values()[value + 2];
	}

	/** The value as Fathom writes it: −2 for a loss up to 2 for a win. */
	int value() {
		return ordinal() - 2;
	}
}
