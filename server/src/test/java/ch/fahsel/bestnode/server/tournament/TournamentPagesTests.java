package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The tournaments page pages through the tournaments of each status. */
class TournamentPagesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-17T10:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	@Test
	void pagesNewestFirstWithTheTotal() {
		List<Tournament> stored = new ArrayList<>();
		for (int at = 0; at < 5; at++) {
			stored.add(stored(new UUID(1, at), TournamentStatus.FINISHED, T0.plusSeconds(at), null, null));
		}
		Tournaments restarted = new Tournaments(stored, PROPERTIES, UUID::randomUUID, new Effects());

		TournamentPage first = page(restarted, TournamentStatus.FINISHED, 0, 2);
		assertThat(first.tournaments()).extracting(TournamentSummary::id).containsExactly(new UUID(1, 4), new UUID(1, 3));
		assertThat(first.total()).isEqualTo(5);
		assertThat(first.page()).isZero();
		assertThat(first.pageSize()).isEqualTo(2);
		assertThat(page(restarted, TournamentStatus.FINISHED, 2, 2).tournaments()).extracting(TournamentSummary::id)
			.containsExactly(new UUID(1, 0));
		assertThat(page(restarted, TournamentStatus.FINISHED, 3, 2).tournaments()).isEmpty();
		assertThat(page(restarted, TournamentStatus.CANCELLED, 0, 2).total()).isZero();
	}

	@Test
	void leavesOutOccurrencesOfASeriesCancelledBeforeTheirStart() {
		Tournaments restarted = new Tournaments(List.of(
				stored(new UUID(2, 1), TournamentStatus.CANCELLED, T0, UUID.randomUUID(), "skipped by root"),
				stored(new UUID(2, 2), TournamentStatus.CANCELLED, T0.plusSeconds(1), null, null)), PROPERTIES,
				UUID::randomUUID, new Effects());

		TournamentPage cancelled = page(restarted, TournamentStatus.CANCELLED, 0, 20);
		assertThat(cancelled.tournaments()).extracting(TournamentSummary::id).containsExactly(new UUID(2, 2));
		assertThat(cancelled.total()).isEqualTo(1);
	}

	@Test
	void pagesThoseOpenForEntriesByTheirStartTimeAndTheOthersAfterThem() {
		UUID plain = create("Plain", null, T0);
		UUID later = create("Later", T0.plus(Duration.ofHours(3)), T0.plusSeconds(1));
		UUID newer = create("Newer", null, T0.plusSeconds(2));
		UUID sooner = create("Sooner", T0.plus(Duration.ofHours(2)), T0.plusSeconds(3));

		assertThat(page(TournamentStatus.REGISTERING, 0, 10).tournaments()).extracting(TournamentSummary::id)
			.containsExactly(sooner, later, newer, plain);
	}

	private UUID create(String name, Instant startsAt, Instant now) {
		TournamentSettings settings = new TournamentSettings(name, null, null, null, null, null, null, List.of(), 2,
				null, null);
		Effects created = tournaments.create(startsAt == null ? settings : settings.withStartsAt(startsAt), ALICE, now);
		assertThat(created.failure()).isNull();
		return ((TournamentView) created.reply()).id();
	}

	private TournamentPage page(TournamentStatus status, int page, int size) {
		return page(tournaments, status, page, size);
	}

	private static TournamentPage page(Tournaments of, TournamentStatus status, int page, int size) {
		Effects effects = of.page(status, ALICE, true, page, size);
		assertThat(effects.failure()).isNull();
		return (TournamentPage) effects.reply();
	}

	private static Tournament stored(UUID id, TournamentStatus status, Instant createdAt, UUID seriesId, String note) {
		TournamentSettings settings = new TournamentSettings("Cup " + id, null, null, null, null, null, null, List.of(),
				2, null, null)
			.withDefaults(PROPERTIES);
		return new Tournament(id, settings, status, createdAt, null, createdAt, List.of(), List.of(), ALICE.id(),
				"alice", List.of(), List.of(), null, null, seriesId, note);
	}
}
