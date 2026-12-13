package ch.fahsel.bestnode.server.account;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * Counts attempts per key (a login, an IP address, an e-mail address) within a window, in memory: one server
 * instance (F05). Old attempts fall out as they age; keys without attempts are forgotten.
 */
@Component
class Throttle {

	/** Beyond this many keys, empty ones are swept on the next record. */
	private static final int SWEEP_AT = 10_000;

	private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

	/** Refuses with 429 and a Retry-After when the key has {@code max} attempts within the window. */
	void check(String key, int max, Duration window, Instant now) {
		Deque<Instant> times = attempts.get(key);
		if (times == null) {
			return;
		}
		synchronized (times) {
			prune(times, window, now);
			if (times.size() >= max) {
				Duration wait = Duration.between(now, times.peekFirst().plus(window));
				throw Refusal.tooMany(wait.isNegative() ? Duration.ZERO : wait);
			}
		}
	}

	/** Counts an attempt. */
	void record(String key, Duration window, Instant now) {
		if (attempts.size() > SWEEP_AT) {
			attempts.entrySet().removeIf(entry -> {
				synchronized (entry.getValue()) {
					prune(entry.getValue(), window, now);
					return entry.getValue().isEmpty();
				}
			});
		}
		Deque<Instant> times = attempts.computeIfAbsent(key, any -> new ArrayDeque<>());
		synchronized (times) {
			prune(times, window, now);
			times.addLast(now);
		}
	}

	/** Checks, then counts the attempt. */
	void attempt(String key, int max, Duration window, Instant now) {
		check(key, max, window, now);
		record(key, window, now);
	}

	/** Forgets every attempt. */
	void clear() {
		attempts.clear();
	}

	private static void prune(Deque<Instant> times, Duration window, Instant now) {
		while (!times.isEmpty() && !times.peekFirst().plus(window).isAfter(now)) {
			times.removeFirst();
		}
	}
}
