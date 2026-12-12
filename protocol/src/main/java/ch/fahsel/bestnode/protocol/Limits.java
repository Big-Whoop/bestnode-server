package ch.fahsel.bestnode.protocol;

/**
 * How much of its machine a client lets its engines use at the same time (since 0.5).
 *
 * @param loaded how many engine processes may run at once, at least 1
 * @param busy how many engines may search or ponder at once, at least 1 and at most {@code loaded}
 */
public record Limits(int loaded, int busy) {

	/** What a client without limits (protocol 0.4 and older, one engine) stands for: one game at a time. */
	public static final Limits ONE_GAME = new Limits(1, 1);

	/** Whether the values are in range: both at least 1, {@code busy} at most {@code loaded}. */
	public boolean valid() {
		return loaded >= 1 && busy >= 1 && busy <= loaded;
	}
}
