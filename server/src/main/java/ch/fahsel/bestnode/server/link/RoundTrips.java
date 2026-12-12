package ch.fahsel.bestnode.server.link;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * The round trips of one connection: when each ping was sent, and the median of the latest answers. Pings are
 * sent on a timer and answered on the connection's thread, so the methods are synchronized.
 */
final class RoundTrips {

	/** Pings without an answer are forgotten beyond this many. */
	private static final int OPEN_PINGS = 16;

	private final int samples;

	private final Map<Long, Long> sentAt = new HashMap<>();

	private final Deque<Long> latest = new ArrayDeque<>();

	private long median;

	RoundTrips(int samples) {
		this.samples = samples;
	}

	synchronized void sent(long nonce, long at) {
		if (sentAt.size() >= OPEN_PINGS) {
			sentAt.keySet().stream().min(Long::compare).ifPresent(sentAt::remove);
		}
		sentAt.put(nonce, at);
	}

	/** Records the answer to a ping; an unknown nonce is ignored. Returns whether it was known. */
	synchronized boolean answered(long nonce, long at) {
		Long sent = sentAt.remove(nonce);
		if (sent == null) {
			return false;
		}
		latest.addLast(Math.max(0, at - sent));
		while (latest.size() > samples) {
			latest.removeFirst();
		}
		long[] sorted = latest.stream().mapToLong(Long::longValue).sorted().toArray();
		median = sorted.length % 2 == 1 ? sorted[sorted.length / 2]
				: (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
		return true;
	}

	/** The median of the latest round trips in milliseconds; 0 before the first. */
	synchronized long median() {
		return median;
	}

	@Override
	public synchronized String toString() {
		return "RoundTrips" + Arrays.toString(latest.toArray());
	}
}
