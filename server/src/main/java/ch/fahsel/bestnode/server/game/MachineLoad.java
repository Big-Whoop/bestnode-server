package ch.fahsel.bestnode.server.game;

/**
 * How many engines searched at once on each side's machine (F20): the busy engines of the side's client over all its
 * running games, this one included. A side alone on its machine has load 1; {@code null} where unknown, such as in
 * games from before F20 or a side whose client was away the whole time.
 *
 * @param white White's machine
 * @param black Black's machine
 */
public record MachineLoad(Integer white, Integer black) {

	/** Nothing known. */
	public static final MachineLoad UNKNOWN = new MachineLoad(null, null);

	/** The higher value of each side; a side unknown in one is taken from the other. */
	public MachineLoad max(MachineLoad other) {
		return new MachineLoad(max(white, other.white), max(black, other.black));
	}

	private static Integer max(Integer one, Integer other) {
		if (one == null) {
			return other;
		}
		return other == null ? one : Math.max(one, other);
	}
}
