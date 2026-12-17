package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Features;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class RankingsLifecycleTests {

	@Test
	void computesAtStartThenOnlyWhenARatedGameHasEndedAtMostOnceAMinute() {
		FakeStore store = new FakeStore();
		RankingsLifecycle lifecycle = new RankingsLifecycle(store, new FakePeriods());

		StepVerifier.withVirtualTime(lifecycle::run)
			.expectSubscription()
			.assertNext(rankings -> assertThat(rankings).containsKeys(Variant.STANDARD, Variant.CHESS960))
			.thenAwait(Duration.ofMinutes(3))
			.expectNoEvent(Duration.ZERO)
			.then(() -> store.fingerprint.set("2@later"))
			.thenAwait(Duration.ofSeconds(59))
			.expectNoEvent(Duration.ZERO)
			.thenAwait(Duration.ofSeconds(1))
			.assertNext(rankings -> assertThat(store.computations.get()).isEqualTo(2))
			.thenCancel()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	void triesAFailedComputationAgainAMinuteLater() {
		FakeStore store = new FakeStore();
		store.failures.set(1);

		StepVerifier.withVirtualTime(new RankingsLifecycle(store, new FakePeriods())::run)
			.expectSubscription()
			.expectNoEvent(Duration.ofSeconds(59))
			.thenAwait(Duration.ofSeconds(1))
			.assertNext(rankings -> assertThat(store.computations.get()).isEqualTo(2))
			.thenAwait(Duration.ofMinutes(3))
			.expectNoEvent(Duration.ZERO)
			.thenCancel()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	void writesTheDaysSnapshotOfEveryListedSetupOnly() {
		FakeStore store = new FakeStore();
		for (int i = 0; i < 12; i++) {
			store.games.add(game(i, "u1/pc/a", "u2/pc/b", 1));
			store.games.add(game(i, "u2/pc/b", "u1/pc/a", 2));
		}
		store.games.add(game(99, "u1/pc/a", "u3/pc/c", 2));
		Instant now = Instant.parse("2026-12-13T23:30:00Z");

		Map<Variant, RankingsLifecycle.Computed> rankings = new RankingsLifecycle(store, new FakePeriods()).compute(now)
			.block(Duration.ofSeconds(5));

		assertThat(rankings.get(Variant.STANDARD).all().setups()).hasSize(3);
		assertThat(store.snapshots).extracting(snapshot -> snapshot.row().setup())
			.as("twice per listed setup: the fake has the same games in both variants")
			.containsExactlyInAnyOrder("u1/pc/a", "u2/pc/b", "u1/pc/a", "u2/pc/b");
		assertThat(store.snapshots).allSatisfy(snapshot -> assertThat(snapshot.day()).isEqualTo(LocalDate.parse("2026-12-13")));
		assertThat(store.assigned.get()).as("the new games' setups are assigned first").isTrue();
	}

	@Test
	void fitsTheCurrentMonthSeasonAndYearOverTheirOwnGamesOnly() {
		FakeStore store = new FakeStore();
		Instant november = Instant.parse("2026-11-20T10:00:00Z");
		Instant december = Instant.parse("2026-12-05T10:00:00Z");
		for (int i = 0; i < 12; i++) {
			store.games.add(game(i, "u1/pc/a", "u2/pc/b", 2, november));
			store.games.add(game(i, "u2/pc/b", "u1/pc/a", 0, november));
		}
		for (int i = 20; i < 25; i++) {
			store.games.add(game(i, "u1/pc/a", "u3/pc/c", 0, december));
		}
		Instant now = Instant.parse("2026-12-17T12:00:00Z");

		RankingsLifecycle.Computed standard = new RankingsLifecycle(store, new FakePeriods()).compute(now)
			.block(Duration.ofSeconds(5))
			.get(Variant.STANDARD);

		assertThat(standard.all().setups()).hasSize(3);
		RankingsLifecycle.Current month = standard.current().get(Period.Kind.MONTH);
		assertThat(month.period().key()).isEqualTo("2026-12");
		assertThat(month.ranking().setups()).as("only December's games: a against c")
			.extracting(Rankings.SetupRow::setup)
			.containsExactly("u3/pc/c", "u1/pc/a");
		assertThat(month.ranking().setups()).allSatisfy(row -> assertThat(row.games()).isEqualTo(5));
		assertThat(standard.current().get(Period.Kind.SEASON).period().key()).isEqualTo("2026-winter");
		assertThat(standard.current().get(Period.Kind.SEASON).ranking().setups()).hasSize(2);
		assertThat(standard.current().get(Period.Kind.YEAR).ranking().setups()).as("November and December").hasSize(3);
	}

	@Test
	void freezesEveryEndedPeriodOnceFromItsOwnGames() {
		FakeStore store = new FakeStore();
		for (int i = 0; i < 12; i++) {
			store.games.add(game(i, "u1/pc/a", "u2/pc/b", 2, Instant.parse("2026-10-20T10:00:00Z")));
			store.games.add(game(i, "u2/pc/b", "u1/pc/a", 1, Instant.parse("2026-10-20T11:00:00Z")));
		}
		store.games.add(game(30, "u1/pc/a", "u3/pc/c", 2, Instant.parse("2026-12-31T23:59:00Z")));
		store.games.add(game(31, "u3/pc/c", "u1/pc/a", 2, Instant.parse("2027-01-01T00:01:00Z")));
		FakePeriods periods = new FakePeriods();
		RankingsLifecycle lifecycle = new RankingsLifecycle(store, periods);

		lifecycle.compute(Instant.parse("2027-02-03T08:00:00Z")).block(Duration.ofSeconds(5));

		assertThat(periods.frozen.keySet()).as("after a downtime: every ended period since the first game, each variant")
			.contains("standard/month/2026-10", "standard/month/2026-11", "standard/month/2026-12",
					"standard/month/2027-01", "standard/season/2026-autumn", "standard/year/2026",
					"chess960/month/2027-01")
			.doesNotContain("standard/month/2026-09", "standard/month/2027-02", "standard/season/2026-winter",
					"standard/year/2027");
		assertThat(periods.frozen.get("standard/month/2026-11").setups()).as("a month without games").isEmpty();
		assertThat(periods.frozen.get("standard/month/2026-12").setups()).extracting(Rankings.SetupRow::games)
			.containsExactly(1, 1);
		assertThat(periods.frozen.get("standard/month/2027-01").setups()).extracting(Rankings.SetupRow::games)
			.containsExactly(1, 1);
		assertThat(periods.frozen.get("standard/year/2026").setups()).extracting(Rankings.SetupRow::games)
			.containsExactlyInAnyOrder(25, 24, 1);
		assertThat(periods.frozen.get("standard/month/2026-10").computedAt())
			.isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));

		int writes = periods.writes.get();
		lifecycle.compute(Instant.parse("2027-02-03T09:00:00Z")).block(Duration.ofSeconds(5));
		assertThat(periods.writes.get()).as("frozen periods are not written again").isEqualTo(writes);
	}

	@Test
	void computesFourRankingsPerVariantOverTwentyThousandGamesWellWithinTheTimeout() {
		FakeStore store = new FakeStore();
		Instant start = Instant.parse("2026-01-01T00:00:00Z");
		java.util.Random random = new java.util.Random(51);
		for (int i = 0; i < 20_000; i++) {
			int white = random.nextInt(40);
			int black = (white + 1 + random.nextInt(39)) % 40;
			store.games.add(new Rankings.RatedGame(UUID.nameUUIDFromBytes(new byte[] { 2 }), "Cup", Visibility.PUBLIC,
					i, 1, 1, "u" + white + "/pc/e", "u" + black + "/pc/e", random.nextInt(3),
					start.plusSeconds(i * 1_500L), null, null, null, null, 100 + white, 100 + black));
		}
		FakePeriods periods = new FakePeriods();
		Instant now = Instant.parse("2026-12-17T12:00:00Z");
		RankingsLifecycle lifecycle = new RankingsLifecycle(store, periods);
		lifecycle.compute(now).block(Duration.ofSeconds(50));

		long before = System.nanoTime();
		var computed = lifecycle.compute(now).block(Duration.ofSeconds(50));
		Duration took = Duration.ofNanos(System.nanoTime() - before);

		assertThat(computed.get(Variant.STANDARD).current().get(Period.Kind.YEAR).ranking().setups()).hasSize(40);
		assertThat(took).as("a run after the backfill, against the 50 s limit").isLessThan(Duration.ofSeconds(20));
	}

	@Test
	void listsTheEndedPeriodsSinceTheFirstGame() {
		var games = List.of(game(1, "u1/pc/a", "u2/pc/b", 1, Instant.parse("2026-11-30T23:59:59Z")));
		assertThat(RankingsLifecycle.ended(Period.Kind.MONTH, games, Instant.parse("2027-01-01T00:02:00Z")))
			.extracting(Period::key)
			.containsExactly("2026-11", "2026-12");
		assertThat(RankingsLifecycle.ended(Period.Kind.MONTH, games, Instant.parse("2027-01-01T00:01:59Z")))
			.as("a game of December may still be written")
			.extracting(Period::key)
			.containsExactly("2026-11");
		assertThat(RankingsLifecycle.ended(Period.Kind.MONTH, games, Instant.parse("2026-12-31T23:59:59Z")))
			.extracting(Period::key)
			.containsExactly("2026-11");
		assertThat(RankingsLifecycle.ended(Period.Kind.YEAR, games, Instant.parse("2026-12-31T23:59:59Z"))).isEmpty();
		assertThat(RankingsLifecycle.ended(Period.Kind.MONTH, List.of(), Instant.parse("2027-01-01T00:05:00Z")))
			.isEmpty();
	}

	@Test
	void seedsAnEngineByTheSetupOfItsFeaturesElseByItsSetupThatPlayedLast() {
		Instant t = Instant.parse("2026-12-10T10:00:00Z");
		var eight = new Rankings.SetupRow(1, 1, "u1/pc/sf", "u1", "u1/pc", "sf", null, "SF 17", "Ryzen", 8L, 256L, 50.0,
				20.0, 30, 0.6, false, true, t.plusSeconds(60), "SF");
		var sixteen = new Rankings.SetupRow(2, 2, "u1/pc/sf", "u1", "u1/pc", "sf", null, "SF 17", "Ryzen", 16L, 256L,
				80.0, 20.0, 30, 0.7, false, true, t, "SF");
		var ranking = new Rankings.Ranking(t, List.of(sixteen, eight), List.of(), List.of());

		assertThat(RankingsLifecycle.rating(ranking, "u1/pc/sf", "SF 17", new Features("Ryzen", 16L, 256L)))
			.isEqualTo(80.0);
		assertThat(RankingsLifecycle.rating(ranking, "u1/pc/sf", "SF 18", new Features("Ryzen", 16L, 256L)))
			.as("a new version without a rating yet: the setup that played last").isEqualTo(50.0);
		assertThat(RankingsLifecycle.rating(ranking, "u1/pc/sf", "SF 17", null)).isEqualTo(50.0);
		assertThat(RankingsLifecycle.rating(ranking, "u2/pc/sf", "SF 17", null)).isNull();
	}

	@Test
	void ranksAnEngineByThePlaceOfTheSetupOfItsFeatures() {
		Instant t = Instant.parse("2026-12-10T10:00:00Z");
		var listed = new Rankings.SetupRow(1, 2, "u1/pc/sf", "u1", "u1/pc", "sf", null, "SF 17", "Ryzen", 16L, 256L,
				80.0, 20.0, 30, 0.7, false, true, t, "SF");
		var provisional = new Rankings.SetupRow(2, 1, "u1/pc/sf", "u1", "u1/pc", "sf", null, "SF 17", "Ryzen", 8L, 256L,
				90.0, 60.0, 5, 0.6, true, true, t.plusSeconds(60), "SF");
		var apart = new Rankings.SetupRow(null, 3, "u2/pc/lc0", "u2", "u2/pc", "lc0", null, "Lc0", null, null, null,
				null, null, 4, 0.5, true, false, t, "Lc0");
		var ranking = new Rankings.Ranking(t, List.of(listed, provisional, apart), List.of(), List.of());

		assertThat(RankingsLifecycle.rank(ranking, "u1/pc/sf", "SF 17", new Features("Ryzen", 16L, 256L)))
			.isEqualTo(new RankingsLifecycle.SiteRank(1, false, 2));
		assertThat(RankingsLifecycle.rank(ranking, "u1/pc/sf", "SF 17", new Features("Ryzen", 8L, 256L)))
			.isEqualTo(new RankingsLifecycle.SiteRank(2, true, 1));
		assertThat(RankingsLifecycle.rank(ranking, "u1/pc/sf", "SF 18", null))
			.as("unknown features: the setup that played last").isEqualTo(new RankingsLifecycle.SiteRank(2, true, 1));
		assertThat(RankingsLifecycle.rank(ranking, "u2/pc/lc0", "Lc0", null)).as("not connected, no place").isNull();
		assertThat(RankingsLifecycle.rank(ranking, "u3/pc/sf", "SF 17", null)).isNull();
		assertThat(new RankingsLifecycle(new FakeStore(), new FakePeriods()).rank(Variant.STANDARD, "u1/pc/sf", "SF 17", null))
			.as("before the first computation").isNull();
	}

	private static Rankings.RatedGame game(int round, String white, String black, int whiteHalves) {
		return game(round, white, black, whiteHalves, Instant.parse("2026-12-10T10:00:00Z"));
	}

	private static Rankings.RatedGame game(int round, String white, String black, int whiteHalves, Instant endedAt) {
		return new Rankings.RatedGame(UUID.nameUUIDFromBytes(new byte[] { 1 }), "Cup", Visibility.PUBLIC, round, 1,
				white.compareTo(black) < 0 ? 1 : 2, white, black, whiteHalves, endedAt, null, null, null, null,
				white.charAt(1) - '0', black.charAt(1) - '0');
	}

	/** Frozen periods in memory, by {@code <variant>/<kind>/<key>}. */
	private static final class FakePeriods extends PeriodStore {

		final Map<String, Rankings.Ranking> frozen = new java.util.concurrent.ConcurrentHashMap<>();

		final AtomicInteger writes = new AtomicInteger();

		FakePeriods() {
			super(null, null);
		}

		@Override
		Flux<String> frozenKeys(Variant variant, Period.Kind kind) {
			String prefix = name(variant) + "/" + kind.value() + "/";
			return Flux.fromIterable(List.copyOf(frozen.keySet()))
				.filter(key -> key.startsWith(prefix))
				.map(key -> key.substring(prefix.length()));
		}

		@Override
		Mono<Void> freeze(Variant variant, Period period, Rankings.Ranking ranking, Instant now) {
			return Mono.fromRunnable(() -> {
				writes.incrementAndGet();
				frozen.put(name(variant) + "/" + period.kind().value() + "/" + period.key(), ranking);
			});
		}

		private static String name(Variant variant) {
			return variant == Variant.CHESS960 ? "chess960" : "standard";
		}
	}

	private static final class FakeStore extends RankingStore {

		final AtomicReference<String> fingerprint = new AtomicReference<>("1@first");

		final AtomicInteger computations = new AtomicInteger();

		final AtomicInteger failures = new AtomicInteger();

		final List<Rankings.RatedGame> games = new ArrayList<>();

		final List<Snapshot> snapshots = new ArrayList<>();

		final AtomicReference<Boolean> assigned = new AtomicReference<>(false);

		FakeStore() {
			super(null);
		}

		@Override
		Mono<String> fingerprint() {
			return Mono.fromSupplier(fingerprint::get);
		}

		@Override
		Flux<Machine> machines() {
			computations.incrementAndGet();
			return failures.getAndUpdate(left -> Math.max(0, left - 1)) > 0
					? Flux.error(new IllegalStateException("database away")) : Flux.empty();
		}

		@Override
		Flux<String> closedUsers() {
			return Flux.empty();
		}

		@Override
		Mono<Void> assignSetups() {
			return Mono.fromRunnable(() -> assigned.set(true));
		}

		@Override
		Flux<Rankings.Setup> setups() {
			return Flux.fromIterable(List.of(new Rankings.Setup(1, "u1/pc/a", null, null, null, null, false),
					new Rankings.Setup(2, "u2/pc/b", null, null, null, null, false),
					new Rankings.Setup(3, "u3/pc/c", null, null, null, null, false)));
		}

		@Override
		Flux<Rankings.RatedGame> games(Variant variant) {
			return Flux.fromIterable(games);
		}

		@Override
		Mono<Void> snapshot(LocalDate day, Variant variant, Rankings.SetupRow row) {
			return Mono.fromRunnable(() -> snapshots.add(new Snapshot(day, row)));
		}

		record Snapshot(LocalDate day, Rankings.SetupRow row) {
		}
	}
}
