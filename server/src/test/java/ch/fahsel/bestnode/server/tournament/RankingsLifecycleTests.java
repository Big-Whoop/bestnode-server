package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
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
		RankingsLifecycle lifecycle = new RankingsLifecycle(store);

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

		StepVerifier.withVirtualTime(new RankingsLifecycle(store)::run)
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

		Map<Variant, Rankings.Ranking> rankings = new RankingsLifecycle(store).compute(now).block(Duration.ofSeconds(5));

		assertThat(rankings.get(Variant.STANDARD).setups()).hasSize(3);
		assertThat(store.snapshots).extracting(snapshot -> snapshot.row().setup())
			.as("twice per listed setup: the fake has the same games in both variants")
			.containsExactlyInAnyOrder("u1/pc/a", "u2/pc/b", "u1/pc/a", "u2/pc/b");
		assertThat(store.snapshots).allSatisfy(snapshot -> assertThat(snapshot.day()).isEqualTo(LocalDate.parse("2026-12-13")));
		assertThat(store.from.get()).isEqualTo(now.minus(Duration.ofDays(180)));
	}

	private static Rankings.RatedGame game(int round, String white, String black, int whiteHalves) {
		return new Rankings.RatedGame(UUID.nameUUIDFromBytes(new byte[] { 1 }), "Cup", Visibility.PUBLIC, round, 1,
				white.compareTo(black) < 0 ? 1 : 2, white, black, whiteHalves, Instant.parse("2026-12-10T10:00:00Z"),
				null, null);
	}

	private static final class FakeStore extends RankingStore {

		final AtomicReference<String> fingerprint = new AtomicReference<>("1@first");

		final AtomicInteger computations = new AtomicInteger();

		final AtomicInteger failures = new AtomicInteger();

		final List<Rankings.RatedGame> games = new ArrayList<>();

		final List<Snapshot> snapshots = new ArrayList<>();

		final AtomicReference<Instant> from = new AtomicReference<>();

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
		Flux<Rankings.RatedGame> games(Variant variant, Instant start, Instant end) {
			from.set(start);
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
