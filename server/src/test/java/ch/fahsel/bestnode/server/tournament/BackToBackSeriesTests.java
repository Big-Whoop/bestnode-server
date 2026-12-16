package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Back-to-back series: the next tournament starts when the previous one ends (F45, ADR 0061). */
class BackToBackSeriesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	/** Monday 2026-12-14, 18:00 in Zurich. */
	private static final Instant T0 = Instant.parse("2026-12-14T17:00:00Z");

	/** The first start, 20:00 in Zurich. */
	private static final Instant FIRST = Instant.parse("2026-12-14T19:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Account DAVE = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);

	private static final Account ERIN = new Account(UUID.randomUUID(), "erin", "erin@example.org", false);

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void theFirstOpensBeforeItsFirstStartAndTheNextOpensWhenItStartsAndStartsWhenItEnds() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		assertThat(series.nextStart()).isEqualTo(FIRST);
		assertThat(series.upcoming()).extracting(SeriesView.Upcoming::name).containsExactly("Nonstop #1");
		assertThat(work(FIRST.minus(Duration.ofMinutes(61))).opens()).isEmpty();

		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		TournamentView first = open(work(opens), opens);

		assertThat(first.settings().name()).isEqualTo("Nonstop #1");
		assertThat(first.settings().startsAt()).isEqualTo(FIRST);
		assertThat(first.start().seriesNumber()).isEqualTo(1);
		assertThat(work(opens.plusSeconds(5)).opens()).isEmpty();
		enter(first.id(), BOB, "bob/pc");
		enter(first.id(), CAROL, "carol/pc");
		assertThat(work(FIRST.minusSeconds(5)).starts()).isEmpty();
		assertThat(work(FIRST).starts()).containsExactly(new SeriesWork.Start(first.id(), ADMIN.id()));
		assertOk(tournaments.start(first.id(), ADMIN, FIRST));

		// the next one opens at once, takes entries while the first runs and waits for its end
		Instant next = FIRST.plusSeconds(5);
		TournamentView second = open(work(next), next);
		assertThat(second.settings().name()).isEqualTo("Nonstop #2");
		assertThat(second.settings().startsAt()).isNull();
		assertThat(second.start().afterId()).isEqualTo(first.id());
		assertThat(second.start().afterName()).isEqualTo("Nonstop #1");
		assertThat(second.start().startsAt()).isNull();
		assertThat(seriesView(series.id()).upcoming()).singleElement()
			.satisfies(upcoming -> assertThat(upcoming.after()).isEqualTo("Nonstop #1"));
		enter(second.id(), DAVE, "dave/pc");
		enter(second.id(), ERIN, "erin/pc");
		assertThat(work(FIRST.plus(Duration.ofHours(3))).starts()).isEmpty();
		assertThat(view(tournaments.view(second.id())).status()).isEqualTo(TournamentStatus.REGISTERING);

		Instant ended = FIRST.plus(Duration.ofHours(3)).plusSeconds(2);
		assertOk(tournaments.cancel(first.id(), ADMIN, ended));

		assertThat(work(ended.plusSeconds(3)).starts()).containsExactly(new SeriesWork.Start(second.id(), ADMIN.id()));
		assertThat(view(tournaments.view(second.id())).start().afterId()).isNull();
	}

	@Test
	void aBreakDelaysTheNextStartAfterTheEnd() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		series(ADMIN, rule(FIRST, null, 5));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		UUID first = open(work(opens), opens).id();
		enter(first, BOB, "bob/pc");
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, FIRST));
		UUID second = open(work(FIRST.plusSeconds(5)), FIRST.plusSeconds(5)).id();
		enter(second, DAVE, "dave/pc");
		enter(second, ERIN, "erin/pc");
		assertThat(view(tournaments.view(second)).start().breakMinutes()).isEqualTo(5);

		Instant ended = FIRST.plus(Duration.ofHours(1));
		assertOk(tournaments.cancel(first, ADMIN, ended));

		StartView during = view(tournaments.view(second)).start();
		assertThat(during.startsAt()).isEqualTo(ended.plus(Duration.ofMinutes(5)));
		assertThat(during.breakMinutes()).isEqualTo(5);
		assertThat(work(ended.plus(Duration.ofMinutes(4))).starts()).isEmpty();
		assertThat(work(ended.plus(Duration.ofMinutes(5))).starts())
			.containsExactly(new SeriesWork.Start(second, ADMIN.id()));
	}

	@Test
	void withTooFewEntriesItWaitsWithoutALimit() {
		connect("bob/pc", "carol/pc");
		series(ADMIN, rule(FIRST, null, 0));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		UUID first = open(work(opens), opens).id();
		enter(first, BOB, "bob/pc");
		assertThat(work(FIRST).starts()).hasSize(1);
		Effects refused = tournaments.start(first, ADMIN, FIRST);
		assertRefused(refused, 409);
		tournaments.startRefused(first, refused.failure().reason(), true, FIRST);
		assertThat(work(FIRST.plusSeconds(30)).starts()).isEmpty();

		Instant later = FIRST.plus(Duration.ofHours(5));
		assertThat(work(later).starts()).containsExactly(new SeriesWork.Start(first, ADMIN.id()));

		TournamentView waiting = view(tournaments.view(first));
		assertThat(waiting.status()).isEqualTo(TournamentStatus.REGISTERING);
		assertThat(waiting.start().waitingReason()).contains("at least 2 entries");
		assertThat(waiting.start().until()).isNull();
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, later));
	}

	@Test
	void whenNothingRunsTheNextOpensWithItsRegistrationTime() {
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		UUID first = open(work(opens), opens).id();

		Instant cancelled = FIRST.plus(Duration.ofMinutes(10));
		assertOk(tournaments.delete(first, ADMIN));
		assertThat(seriesView(series.id()).upcoming()).singleElement()
			.satisfies(upcoming -> assertThat(upcoming.name()).isEqualTo("Nonstop #2"));
		TournamentView second = open(work(cancelled.plusSeconds(5)), cancelled.plusSeconds(5));

		assertThat(second.settings().name()).isEqualTo("Nonstop #2");
		assertThat(second.settings().startsAt()).isEqualTo(cancelled.plusSeconds(5).plus(Duration.ofMinutes(60)));

		// pause and resume: nothing opens while paused, the next opens with its registration time after it
		assertOk(tournaments.delete(second.id(), ADMIN));
		assertOk(tournaments.pauseSeries(series.id(), true, ADMIN, cancelled.plusSeconds(11)));
		assertThat(work(cancelled.plusSeconds(15)).opens()).isEmpty();
		assertOk(tournaments.pauseSeries(series.id(), false, ADMIN, cancelled.plusSeconds(20)));
		Instant resumed = cancelled.plusSeconds(25);
		TournamentView third = open(work(resumed), resumed);
		assertThat(third.settings().name()).isEqualTo("Nonstop #3");
		assertThat(third.settings().startsAt()).isEqualTo(resumed.plus(Duration.ofMinutes(60)));
	}

	@Test
	void aFirstStartThatPassedWhilePausedIsNotUsed() {
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		assertOk(tournaments.pauseSeries(series.id(), true, ADMIN, T0));
		assertOk(tournaments.pauseSeries(series.id(), false, ADMIN, FIRST.plus(Duration.ofHours(1))));

		Instant now = FIRST.plus(Duration.ofHours(1)).plusSeconds(5);
		SeriesView page = (SeriesView) tournaments.seriesOne(series.id(), ADMIN, true, now).reply();
		assertThat(page.upcoming()).singleElement()
			.satisfies(upcoming -> assertThat(upcoming.due()).isEqualTo(now.plus(Duration.ofMinutes(60))));
		TournamentView first = open(work(now), now);

		assertThat(first.settings().startsAt()).isEqualTo(now.plus(Duration.ofMinutes(60)));
	}

	@Test
	void aChangeOfKindGoesOnInBothDirections() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		UUID first = open(work(opens), opens).id();
		enter(first, BOB, "bob/pc");
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, FIRST));
		UUID second = open(work(FIRST.plusSeconds(5)), FIRST.plusSeconds(5)).id();
		enter(second, DAVE, "dave/pc");
		enter(second, ERIN, "erin/pc");

		// to times: the open one still starts when the one before ends, then the times take over
		var daily = new SeriesRule(List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun"), List.of("20:00"),
				"Europe/Zurich", "2026-12-14", null);
		Instant changed = FIRST.plus(Duration.ofMinutes(10));
		assertOk(tournaments.updateSeries(series.id(), request(daily), ADMIN, changed, null));
		assertThat(work(changed.plusSeconds(5)).starts()).isEmpty();
		assertThat(view(tournaments.view(second)).start().afterName()).isEqualTo("Nonstop #1");
		assertThat(((SeriesView) tournaments.seriesOne(series.id(), ADMIN, true, changed).reply()).upcoming().getFirst()
			.after()).isEqualTo("Nonstop #1");
		Instant ended = FIRST.plus(Duration.ofMinutes(30));
		assertOk(tournaments.cancel(first, ADMIN, ended));
		assertThat(work(ended.plusSeconds(5)).starts()).containsExactly(new SeriesWork.Start(second, ADMIN.id()));
		assertOk(tournaments.start(second, ADMIN, ended.plusSeconds(5)));
		Instant nextDue = FIRST.plus(Duration.ofDays(1));
		assertThat(work(nextDue.minus(Duration.ofMinutes(60))).opens()).extracting(SeriesWork.Open::due)
			.containsExactly(nextDue);

		// and back: the new first start counts again
		Instant again = nextDue.plus(Duration.ofDays(1));
		assertOk(tournaments.cancel(second, ADMIN, nextDue.minus(Duration.ofMinutes(61))));
		assertOk(tournaments.updateSeries(series.id(), request(rule(again, null, 0)), ADMIN,
				nextDue.minus(Duration.ofMinutes(61)), null));
		assertThat(work(again.minus(Duration.ofMinutes(61))).opens()).isEmpty();
		Instant opensAgain = again.minus(Duration.ofMinutes(60));
		TournamentView third = open(work(opensAgain), opensAgain);
		assertThat(third.settings().name()).isEqualTo("Nonstop #3");
		assertThat(third.settings().startsAt()).isEqualTo(again);
	}

	@Test
	void theFirstCanFollowARunningTournament() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		UUID running = view(tournaments.create(settings("Evening", 2), ALICE, T0)).id();
		enter(running, BOB, "bob/pc");
		enter(running, CAROL, "carol/pc");
		assertOk(tournaments.start(running, ALICE, T0));
		assertRefused(tournaments.createSeries(request(rule(null, running, 0)), BOB, 1, T0, null), 400);
		assertRefused(tournaments.createSeries(request(rule(null, UUID.randomUUID(), 0)), ADMIN, 0, T0, null), 400);
		Effects created = tournaments.createSeries(request(rule(null, running, 0)), ALICE, 1, T0, null);
		assertOk(created);
		assertThat(((SeriesView) created.reply()).upcoming()).singleElement()
			.satisfies(upcoming -> assertThat(upcoming.after()).isEqualTo("Evening"));

		Instant now = T0.plusSeconds(5);
		SeriesWork work = work(now);
		assertThat(work.opens()).hasSize(1);
		TournamentView first = view(tournaments.openOccurrence(work.opens().getFirst().seriesId(),
				work.opens().getFirst().due(), ALICE, null, now));
		assertThat(first.start().afterId()).isEqualTo(running);
		enter(first.id(), DAVE, "dave/pc");
		enter(first.id(), ERIN, "erin/pc");
		assertThat(work(T0.plus(Duration.ofHours(1))).starts()).isEmpty();

		assertOk(tournaments.cancel(running, ALICE, T0.plus(Duration.ofHours(2))));

		assertThat(work(T0.plus(Duration.ofHours(2)).plusSeconds(5)).starts())
			.containsExactly(new SeriesWork.Start(first.id(), ALICE.id()));
	}

	@Test
	void theRuleIsChecked() {
		assertRefused(tournaments.createSeries(request(rule(FIRST, UUID.randomUUID(), 0)), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(request(rule(null, null, 0)), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(request(rule(FIRST, null, 31)), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(request(rule(T0.plusSeconds(30), null, 0)), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(request(new SeriesRule(List.of("mon"), List.of("20:00"), "Europe/Zurich",
				null, null, null, true, FIRST, null, 0)), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(request(SeriesRule.ofBackToBack(FIRST, null, 0, "Europe/Zurich",
				"2026-12-13")), ADMIN, 0, T0, null), 400);
		// a whole week of registration ahead is fine: there is no gap between starts to stay below
		assertOk(tournaments.createSeries(new SeriesRequest("Weekly", settings("x", 2), rule(FIRST, null, 0), 10080,
				null, null), ADMIN, 0, T0, null));
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		assertRefused(tournaments.skip(series.id(), FIRST, true, ADMIN, T0), 409);
		// a change that keeps a first start now past is fine
		assertOk(tournaments.updateSeries(series.id(), request(rule(FIRST, null, 3)), ADMIN, FIRST.plusSeconds(60),
				null));
	}

	@Test
	void theLastDateEndsTheSeries() {
		SeriesView series = series(ADMIN, SeriesRule.ofBackToBack(FIRST, null, 0, "Europe/Zurich", "2026-12-14"));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		UUID first = open(work(opens), opens).id();
		assertOk(tournaments.delete(first, ADMIN));

		// midnight in Zurich
		assertThat(work(Instant.parse("2026-12-14T23:00:00Z")).opens()).isEmpty();

		assertThat(seriesView(series.id()).state()).isEqualTo(Series.State.ENDED);
	}

	@Test
	void aRestartKeepsTheNumbers() {
		SeriesView series = series(ADMIN, rule(FIRST, null, 0));
		Instant opens = FIRST.minus(Duration.ofMinutes(60));
		Effects opened = tournaments.openOccurrence(series.id(), opens, ADMIN, null, opens);
		var stored = new ArrayList<SeriesDue>();
		var storedTournaments = new ArrayList<Tournament>();
		opened.writes.forEach(write -> {
			if (write instanceof Effects.SaveDue(SeriesDue due)) {
				stored.add(due);
			}
			if (write instanceof Effects.SaveTournament(Tournament tournament)) {
				storedTournaments.add(tournament);
			}
		});
		assertThat(stored).extracting(SeriesDue::number).containsExactly(1);
		Series kept = new Series(series.id(), ADMIN.id(), "root", series.name(), series.settings(), series.rule(), 60, 30,
				true, Series.State.ACTIVE, T0, T0, T0);

		var restarted = new Tournaments(storedTournaments, PROPERTIES, UUID::randomUUID, new Effects());
		restarted.restoreSeries(List.of(kept), stored);

		assertThat(((SeriesWork) restarted.seriesWork(opens.plusSeconds(30)).reply()).opens()).isEmpty();
		assertOk(restarted.delete(storedTournaments.getFirst().id(), ADMIN));
		Instant now = opens.plusSeconds(45);
		SeriesWork.Open next = ((SeriesWork) restarted.seriesWork(now).reply()).opens().getFirst();
		TournamentView second = view(restarted.openOccurrence(next.seriesId(), next.due(), ADMIN, null, now));
		assertThat(second.settings().name()).isEqualTo("Nonstop #2");
		assertThat(second.start().seriesNumber()).isEqualTo(2);
	}

	private static SeriesRule rule(Instant firstStart, UUID firstAfter, int breakMinutes) {
		return SeriesRule.ofBackToBack(firstStart, firstAfter, breakMinutes, "Europe/Zurich", null);
	}

	private static SeriesRequest request(SeriesRule rule) {
		return new SeriesRequest("Nonstop", settings("ignored", 2), rule, null, null, null);
	}

	private SeriesWork work(Instant now) {
		return (SeriesWork) tournaments.seriesWork(now).reply();
	}

	private TournamentView open(SeriesWork work, Instant now) {
		assertThat(work.opens()).hasSize(1);
		SeriesWork.Open open = work.opens().getFirst();
		return view(tournaments.openOccurrence(open.seriesId(), open.due(), ADMIN, null, now));
	}

	private SeriesView series(Account owner, SeriesRule rule) {
		Effects created = tournaments.createSeries(request(rule), owner, 1, T0, null);
		assertOk(created);
		return (SeriesView) created.reply();
	}

	private SeriesView seriesView(UUID id) {
		Effects found = tournaments.seriesOne(id, ADMIN, true, T0);
		assertOk(found);
		return (SeriesView) found.reply();
	}

	private void connect(String... names) {
		for (String name : names) {
			clients.connect(name, Fakes.limits(8, 8), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	private void enter(UUID id, Account account, String client) {
		assertOk(tournaments.enter(id, account, "open", client, "engine", T0));
	}

	private static TournamentSettings settings(String name, int openSlots) {
		return new TournamentSettings(name, null, null, null, null, null, null, List.of(), openSlots, null, null);
	}

	private static TournamentView view(Effects effects) {
		assertOk(effects);
		return (TournamentView) effects.reply();
	}

	private static void assertOk(Effects effects) {
		assertThat(effects.failure()).as(effects.failure() == null ? "no failure" : effects.failure().reason()).isNull();
	}

	private static void assertRefused(Effects effects, int status) {
		assertThat(effects.failure()).as("a failure").isNotNull();
		assertThat(effects.failure().status()).as(effects.failure().reason()).isEqualTo(status);
	}
}
