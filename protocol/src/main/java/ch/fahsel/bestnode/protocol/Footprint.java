package ch.fahsel.bestnode.protocol;

/**
 * What one process of an engine uses, as its client measured it (since 0.13, F22, ADR 0035).
 *
 * @param threads the search threads it keeps busy, at least 1
 * @param memoryMb its peak memory, in MB, at least 1
 */
public record Footprint(int threads, long memoryMb) {

	/** The most threads of a footprint or a limit. */
	public static final int MAX_THREADS = 1024;

	/** The most memory of a footprint or a limit, in MB: 16 TB. */
	public static final long MAX_MEMORY_MB = 16L * 1024 * 1024;

	/** Whether the values are in range: threads 1 to {@value #MAX_THREADS}, memory 1 MB to 16 TB. */
	public boolean valid() {
		return threads >= 1 && threads <= MAX_THREADS && memoryMb >= 1 && memoryMb <= MAX_MEMORY_MB;
	}

	/** The footprint of two processes that run at the same time. */
	public Footprint plus(Footprint other) {
		return new Footprint(threads + other.threads, memoryMb + other.memoryMb);
	}
}
