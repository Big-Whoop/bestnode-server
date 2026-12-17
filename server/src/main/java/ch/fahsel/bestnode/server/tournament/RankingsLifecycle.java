package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Features;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
 * ended or a day has passed, it gives the new games' sides their setups (F46), fits both variants' rankings over all
 * rated games, keeps them for the API and writes the day's snapshot of every listed setup.
 */
@Component
public class RankingsLifecycle implements SmartLifecycle, SiteRanking {

	private static final Logger LOG = LoggerFactory.getLogger(RankingsLifecycle.class);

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

	/** Both variants' rankings at {@code now}, with the new games' setups assigned and the day's snapshots written. */
	Mono<Map<Variant, Rankings.Ranking>> compute(Instant now) {
		LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
		return store.assignSetups()
			.then(Mono.zip(store.machines().collectMap(RankingStore.Machine::client, RankingStore.Machine::text),
					store.closedUsers().collect(Collectors.toSet()),
					store.setups().collectMap(Rankings.Setup::id)))
			.flatMap(known -> Flux.fromIterable(List.of(Variant.STANDARD, Variant.CHESS960))
				.concatMap(variant -> store.games(variant)
					.collectList()
					.map(games -> Map.entry(variant,
							Rankings.of(games, known.getT3(), known.getT1(), known.getT2(), now)))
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
	 * The rating of the setup an engine will play as in the latest ranking of a variant (F36: a Swiss's seeding, F46):
	 * the setup with its {@code id name} and features, else its setup that played last with a rating; {@code null}
	 * before the first computation or when the engine has no rated setup.
	 */
	Double rating(Variant variant, String entrant, String version, Features features) {
		Rankings.Ranking ranking = latest.get().get(variant);
		return ranking == null ? null : rating(ranking, entrant, version, features);
	}

	/** {@link #rating(Variant, String, String, Features)} in {@code ranking}. */
	static Double rating(Rankings.Ranking ranking, String entrant, String version, Features features) {
		Rankings.SetupRow row = row(ranking, entrant, version, features);
		return row == null ? null : row.elo();
	}

	/**
	 * Where the setup an engine plays as stands in the latest ranking of a variant (F49): its place, listed setups
	 * first by place and then provisional ones by rating, found as {@link #rating} finds it; {@code null} before the
	 * first computation or when the engine has no rated setup.
	 */
	@Override
	public SiteRank rank(Variant variant, String entrant, String version, Features features) {
		Rankings.Ranking ranking = latest.get().get(variant);
		return ranking == null ? null : rank(ranking, entrant, version, features);
	}

	/** {@link #rank(Variant, String, String, Features)} in {@code ranking}. */
	static SiteRank rank(Rankings.Ranking ranking, String entrant, String version, Features features) {
		Rankings.SetupRow row = row(ranking, entrant, version, features);
		return row == null || row.place() == null ? null : new SiteRank(row.place(), row.provisional(), row.id());
	}

	/**
	 * A setup's place in a ranking (F49).
	 *
	 * @param place from 1: listed setups by rating, then provisional ones by rating
	 * @param provisional fewer than 20 games
	 * @param setup the setup's id (F46)
	 */
	public record SiteRank(int place, boolean provisional, long setup) {
	}

	/** The rated row of an engine's setup: the one with its {@code id name} and features, else the one it played last. */
	private static Rankings.SetupRow row(Rankings.Ranking ranking, String entrant, String version, Features features) {
		List<Rankings.SetupRow> rated = ranking.setups()
			.stream()
			.filter(row -> row.elo() != null && row.setup().equals(entrant))
			.toList();
		return rated.stream()
			.filter(row -> features != null && Objects.equals(row.version(), version)
					&& Objects.equals(row.processor(), features.processor())
					&& Objects.equals(row.threads(), features.threads()) && Objects.equals(row.hashMb(), features.hashMb()))
			.findFirst()
			.or(() -> rated.stream().max(Comparator.comparing(Rankings.SetupRow::lastPlayed)))
			.orElse(null);
	}

	/** The latest rankings of a variant, or empty before the first computation. */
	Mono<Rankings.Ranking> ranking(Variant variant) {
		return Mono.fromSupplier(latest::get).mapNotNull(all -> all.get(variant));
	}
}
