package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Keeps the rankings current (F18 part 2): once at start and then, once a minute at most, whenever a rated game has
 * ended or a day has passed, it fits both variants' rankings over the last 180 days, keeps them for the API and
 * writes the day's snapshot of every listed setup.
 */
@Component
public class RankingsLifecycle implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(RankingsLifecycle.class);

	/** The rankings look at the games of this long. */
	static final Duration WINDOW = Duration.ofDays(180);

	private static final Duration EVERY = Duration.ofMinutes(1);

	/** The longest a check or a computation may take before it is given up until the next minute. */
	private static final Duration TIMEOUT = Duration.ofSeconds(50);

	private final RankingStore store;

	/** The latest rankings, per variant, for the API: what the running subscription computed last. */
	private final AtomicReference<Map<Variant, Rankings.Ranking>> latest = new AtomicReference<>(Map.of());

	private Disposable running;

	RankingsLifecycle(RankingStore store) {
		this.store = store;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = run().subscribe(latest::set,
					error -> LOG.error("The rankings stopped: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	/**
	 * The rankings each time a rated game has ended, a machine was described or the day has changed, checked once a
	 * minute. A check counts as done only once its computation succeeded, so a failed one is tried again a minute
	 * later; a check that hangs is cut off, and ticks that come while one runs are dropped.
	 */
	Flux<Map<Variant, Rankings.Ranking>> run() {
		return Flux.defer(() -> {
			AtomicReference<String> done = new AtomicReference<>();
			return Flux.interval(Duration.ZERO, EVERY)
				.onBackpressureDrop()
				.concatMap(tick -> store.fingerprint()
					.timeout(TIMEOUT)
					.map(fingerprint -> fingerprint + "@" + LocalDate.now(ZoneOffset.UTC))
					.filter(key -> !key.equals(done.get()))
					.flatMap(key -> compute(Instant.now()).timeout(TIMEOUT).doOnNext(rankings -> done.set(key)))
					.onErrorResume(error -> {
						LOG.warn("Could not compute the rankings, trying again in a minute: {}", error.getMessage(), error);
						return Mono.empty();
					}), 1);
		});
	}

	/** Both variants' rankings at {@code now}, with the day's snapshots written. */
	Mono<Map<Variant, Rankings.Ranking>> compute(Instant now) {
		Instant from = now.minus(WINDOW);
		LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
		return Mono.zip(store.machines().collectMap(RankingStore.Machine::client, RankingStore.Machine::text),
				store.closedUsers().collect(Collectors.toSet()))
			.flatMap(known -> Flux.fromIterable(List.of(Variant.STANDARD, Variant.CHESS960))
				.concatMap(variant -> store.games(variant, from, now)
					.collectList()
					.map(games -> Map.entry(variant, Rankings.of(games, known.getT1(), known.getT2(), from, now)))
					.flatMap(entry -> snapshots(day, entry.getKey(), entry.getValue()).thenReturn(entry)))
				.collectList()
				.map(entries -> entries.stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
						Map.Entry::getValue))));
	}

	private Mono<Void> snapshots(LocalDate day, Variant variant, Rankings.Ranking ranking) {
		return Flux.fromIterable(ranking.setups())
			.filter(row -> row.connected() && !row.provisional() && row.elo() != null && row.eloError() != null)
			.concatMap(row -> store.snapshot(day, variant, row))
			.then();
	}

	/**
	 * The rating of each rated setup in the latest ranking of a variant, by setup (F36: a Swiss's seeding); empty before
	 * the first computation.
	 */
	Map<String, Double> ratings(Variant variant) {
		Rankings.Ranking ranking = latest.get().get(variant);
		if (ranking == null) {
			return Map.of();
		}
		Map<String, Double> ratings = new HashMap<>();
		ranking.setups().stream().filter(row -> row.elo() != null).forEach(row -> ratings.put(row.setup(), row.elo()));
		return ratings;
	}

	/** The latest rankings of a variant, or empty before the first computation. */
	Mono<Rankings.Ranking> ranking(Variant variant) {
		return Mono.fromSupplier(latest::get).mapNotNull(all -> all.get(variant));
	}
}
