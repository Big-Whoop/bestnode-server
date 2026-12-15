package ch.fahsel.bestnode.server.tournament;

/**
 * The settings of a Swiss (F36).
 *
 * @param rounds how many rounds, 1 to {@value #MAX_ROUNDS}; {@code null} for the default, ⌈log₂ entries⌉ + 2. Never
 *        more than entries − 1 are played.
 */
public record Swiss(Integer rounds) {

	static final int MAX_ROUNDS = 30;

	/** The rounds played with {@code entries} entries: the asked ones or the default, at most entries − 1. */
	int roundsFor(int entries) {
		int asked = rounds != null ? rounds : defaultRounds(entries);
		return Math.max(1, Math.min(asked, entries - 1));
	}

	/** ⌈log₂ entries⌉ + 2. */
	static int defaultRounds(int entries) {
		int log = entries <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(entries - 1);
		return log + 2;
	}
}
