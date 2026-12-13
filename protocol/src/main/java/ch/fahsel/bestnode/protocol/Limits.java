package ch.fahsel.bestnode.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How much of its machine a client lets its engines use at the same time (since 0.5).
 *
 * @param loaded how many engine processes may run at once, at least 1
 * @param busy how many engines may search or ponder at once, at least 1 and at most {@code loaded}
 * @param cores the machine's physical cores, or its logical CPUs where those are unknown (since 0.10); {@code null}
 *        from an older client
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Limits(int loaded, int busy, Integer cores) {

	/** What a client without limits (protocol 0.4 and older, one engine) stands for: one game at a time. */
	public static final Limits ONE_GAME = new Limits(1, 1);

	/** The cores a client is taken to have when it does not say (before 0.10). */
	public static final int UNKNOWN_CORES = 2;

	/** Limits without the machine's cores, as before 0.10. */
	public Limits(int loaded, int busy) {
		this(loaded, busy, null);
	}

	/** Whether the values are in range: both at least 1, {@code busy} at most {@code loaded}, cores at least 1. */
	public boolean valid() {
		return loaded >= 1 && busy >= 1 && busy <= loaded && (cores == null || cores >= 1);
	}

	/** The machine's cores, or {@link #UNKNOWN_CORES} when the client did not say. */
	public int coresOrDefault() {
		return cores == null ? UNKNOWN_CORES : cores;
	}

	/**
	 * How many games one engine of a machine with this many cores plays at once by default (F20): half its cores, at
	 * least 1 and at most 4. Also the client's default {@code busy}.
	 */
	public static int automatic(int cores) {
		return Math.clamp(cores / 2, 1, 4);
	}
}
