package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Start times and recurring tournaments (F34, ADR 0052). */
class SeriesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	/** Monday 2026-12-14, 18:00 in Zurich. */
	private static final Instant T0 = Instant.parse("2026-12-14T17:00:00Z");

	/** Every day at 20:00 in Zurich: 19:00 UTC in December. */
	private static final Instant DUE = Instant.parse("2026-12-14T19:00:00Z");

	private static final Instant NEXT_DUE = DUE.plus(Duration.ofDays(1));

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

	// Start times

	@Test
	void aTournamentStartsByItselfAtItsStartTime() {
		connect("bob/pc", "carol/pc");
		assertRefused(tournaments.create(settings("Soon", 2).withStartsAt(T0.plusSeconds(30)), ALICE, T0), 400);
		UUID id = view(tournaments.create(settings("Friday", 2).withStartsAt(T0.plus(Duration.ofHours(1))), ALICE, T0))
			.id();
		enter(id, BOB, "bob/pc");
		enter(id, CAROL, "carol/pc");
		assertThat(view(tournaments.view(id)).start().startsAt()).isEqualTo(T0.plus(Duration.ofHours(1)));
		assertThat(work(T0.plus(Duration.ofMinutes(59))).starts()).isEmpty();

		SeriesWork due = work(T0.plus(Duration.ofHours(1)));

		assertThat(due.starts()).containsExactly(new SeriesWork.Start(id, ALICE.id()));
		// the scheduler starts it as its owner
		assertOk(tournaments.start(id, ALICE, T0.plus(Duration.ofHours(1))));
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(work(T0.plus(Duration.ofMinutes(61))).starts()).isEmpty();
	}

	@Test
	void startingEarlierClearsTheStartTime() {
		connect("bob/pc", "carol/pc");
		UUID id = view(tournaments.create(settings("Friday", 2).withStartsAt(T0.plus(Duration.ofHours(1))), ALICE, T0))
			.id();
		enter(id, BOB, "bob/pc");
		enter(id, CAROL, "carol/pc");

		assertOk(tournaments.start(id, ALICE, T0.plusSeconds(60)));

		assertThat(view(tournaments.view(id)).settings().startsAt()).isNull();
	}

	@Test
	void aStartWithTooFewEntriesIsRetriedAndThenCancelled() {
		connect("bob/pc", "carol/pc");
		Instant at = T0.plus(Duration.ofHours(1));
		UUID id = view(tournaments.create(settings("Lonely", 2).withStartsAt(at), ALICE, T0)).id();
		enter(id, BOB, "bob/pc");
		assertThat(work(at).starts()).hasSize(1);
		Effects refused = tournaments.start(id, ALICE, at);
		assertRefused(refused, 409);
		tournaments.startRefused(id, refused.failure().reason(), false, at);

		assertThat(work(at.plusSeconds(30)).starts()).isEmpty();
		assertThat(work(at.plusSeconds(60)).starts()).hasSize(1);
		StartView waiting = view(tournaments.view(id)).start();
		assertThat(waiting.waitingReason()).contains("at least 2 entries");
		assertThat(waiting.until()).isEqualTo(at.plus(Duration.ofMinutes(30)));

		work(at.plus(Duration.ofMinutes(31)));

		TournamentView cancelled = view(tournaments.view(id));
		assertThat(cancelled.status()).isEqualTo(TournamentStatus.CANCELLED);
		assertThat(cancelled.start().note()).isEqualTo("not enough entries");
	}

	@Test
	void anEditThatLeavesOutTheStartTimeKeepsItAndOnlyItsOwnCallTakesItAway() {
		connect("bob/pc");
		Instant at = T0.plus(Duration.ofHours(1));
		UUID id = view(tournaments.create(settings("Friday", 2).withStartsAt(at), ALICE, T0)).id();
		enter(id, BOB, "bob/pc");
		work(at);
		Effects refused = tournaments.start(id, ALICE, at);
		tournaments.startRefused(id, refused.failure().reason(), false, at);
		assertThat(view(tournaments.view(id)).start().waitingReason()).isNotNull();

		// the form sends no start time
		assertOk(tournaments.update(id, settings("Friday blitz", 2), ALICE, at.plusSeconds(10), null));
		assertThat(view(tournaments.view(id)).settings().startsAt()).isEqualTo(at);

		// a later start time forgets why the earlier one waited
		assertOk(tournaments.update(id, settings("Friday blitz", 2).withStartsAt(at.plus(Duration.ofHours(1))), ALICE,
				at.plusSeconds(20), null));
		assertThat(view(tournaments.view(id)).start().waitingReason()).isNull();

		assertRefused(tournaments.clearStartsAt(id, BOB), 403);
		assertOk(tournaments.clearStartsAt(id, ALICE));
		assertThat(view(tournaments.view(id)).settings().startsAt()).isNull();
		assertRefused(tournaments.clearStartsAt(id, ALICE), 409);
	}

	@Test
	void anOwnerWhoRunsAnotherGetsTheDueOneQueued() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		UUID running = view(tournaments.create(settings("Running", 2), ALICE, T0)).id();
		enter(running, BOB, "bob/pc");
		enter(running, CAROL, "carol/pc");
		assertOk(tournaments.start(running, ALICE, T0));
		Instant at = T0.plus(Duration.ofHours(1));
		UUID later = view(tournaments.create(settings("Later", 2).withStartsAt(at), ALICE, T0)).id();
		enter(later, DAVE, "dave/pc");
		enter(later, ERIN, "erin/pc");
		work(at);
		Effects refused = tournaments.start(later, ALICE, at);
		assertRefused(refused, 409);

		tournaments.startRefused(later, refused.failure().reason(), false, at);

		assertThat(view(tournaments.view(later)).queue().position()).isEqualTo(1);
		assertThat(work(at.plus(Duration.ofMinutes(5))).starts()).isEmpty();
		// when the running one is cancelled, F33 starts the queued one
		assertThat(tournaments.cancel(running, ALICE, at.plus(Duration.ofMinutes(6))).queuedStarts).containsExactly(later);
	}

	// Series

	@Test
	void onlyAdminsCreateSeriesUnlessUsersMay() {
		assertRefused(tournaments.createSeries(request("Daily"), ALICE, 0, T0, null), 403);
		assertOk(tournaments.createSeries(request("Daily"), ALICE, 1, T0, null));
		assertRefused(tournaments.createSeries(request("Nightly"), ALICE, 1, T0, null), 409);
		assertOk(tournaments.createSeries(request("Daily"), ADMIN, 0, T0, null));
		assertOk(tournaments.createSeries(request("Nightly"), ADMIN, 0, T0, null));
		assertRefused(tournaments.createSeries(request("Daily"), ADMIN, 0, T0, null), 400);
		assertRefused(tournaments.createSeries(null, null, 0, T0, null), 401);
	}

	@Test
	void theRuleAndTheNumbersAreChecked() {
		var rule = new SeriesRule(List.of("mon"), List.of("20:00", "21:00"), "Europe/Zurich", "2026-12-14", null);
		assertRefused(tournaments.createSeries(new SeriesRequest("Hourly", settings("x", 2), rule, 60, null, null), ADMIN,
				0, T0, null), 400);
		assertOk(tournaments.createSeries(new SeriesRequest("Hourly", settings("x", 2), rule, 59, null, null), ADMIN, 0,
				T0, null));
		assertRefused(tournaments.createSeries(new SeriesRequest("Late", settings("x", 2), rule, 10, 241, null), ADMIN, 0,
				T0, null), 400);
		assertRefused(tournaments.createSeries(new SeriesRequest("Bad", settings("x", 2),
				new SeriesRule(List.of("mon"), List.of("20:00"), "Nowhere", "2026-12-14", null), 10, null, null), ADMIN, 0,
				T0, null), 400);
	}

	@Test
	void aCronSeriesOpensAndNamesItsOccurrencesWithTheirTime() {
		// at 20:00 and 22:00 in Zurich on weekdays: 19:00 and 21:00 UTC in December
		var rule = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "0 20,22 * * mon-fri");
		assertRefused(tournaments.createSeries(new SeriesRequest("Cron", settings("x", 2), rule, 120, null, null), ADMIN,
				0, T0, null), 400);
		assertRefused(tournaments.createSeries(new SeriesRequest("Cron", settings("x", 2),
				new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "0 20 * *"), 60, null, null), ADMIN, 0, T0,
				null), 400);
		SeriesView series = series(ADMIN, new SeriesRequest("Cron", settings("x", 2), rule, 60, 30, false));
		assertThat(series.rule().cron()).isEqualTo("0 20,22 * * mon-fri");
		assertThat(series.nextStart()).isEqualTo(DUE);
		assertThat(series.upcoming()).extracting(SeriesView.Upcoming::due).startsWith(DUE, DUE.plus(Duration.ofHours(2)));

		SeriesWork work = work(DUE.minus(Duration.ofMinutes(60)));

		assertThat(work.opens()).containsExactly(new SeriesWork.Open(series.id(), DUE, ADMIN.id(), null));
		assertThat(open(work.opens().getFirst(), ADMIN, DUE.minus(Duration.ofMinutes(60))).settings().name())
			.isEqualTo("Cron 2026-12-14 20:00");
	}

	@Test
	void aCronSeriesMayStartEveryFiveMinutesWhenItOpensLessThanThatBefore() {
		var rule = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "*/5 * * * *");
		assertRefused(tournaments.createSeries(new SeriesRequest("Fives", settings("x", 2), rule, 5, null, null), ADMIN,
				0, T0, null), 400);
		SeriesView series = series(ADMIN, new SeriesRequest("Fives", settings("x", 2), rule, 4, null, null));
		assertThat(series.rule().cron()).isEqualTo("*/5 * * * *");
		assertThat(series.upcoming()).extracting(SeriesView.Upcoming::due)
			.startsWith(series.nextStart(), series.nextStart().plus(Duration.ofMinutes(5)));
	}

	@Test
	void anOccurrenceOpensBeforeItsStartAndStartsAtIt() {
		connect("bob/pc", "carol/pc");
		SeriesView series = series(ADMIN, request("Daily Blitz"));
		assertThat(series.nextStart()).isEqualTo(DUE);
		assertThat(series.upcoming()).hasSize(Tournaments.UPCOMING);
		assertThat(work(DUE.minus(Duration.ofMinutes(61))).opens()).isEmpty();

		SeriesWork work = work(DUE.minus(Duration.ofMinutes(60)));

		assertThat(work.opens()).containsExactly(new SeriesWork.Open(series.id(), DUE, ADMIN.id(), null));
		TournamentView occurrence = open(work.opens().getFirst(), ADMIN, DUE.minus(Duration.ofMinutes(60)));
		assertThat(occurrence.settings().name()).isEqualTo("Daily Blitz 2026-12-14");
		assertThat(occurrence.status()).isEqualTo(TournamentStatus.REGISTERING);
		assertThat(occurrence.settings().startsAt()).isEqualTo(DUE);
		assertThat(occurrence.start().seriesId()).isEqualTo(series.id());
		assertThat(occurrence.start().seriesName()).isEqualTo("Daily Blitz");
		assertThat(occurrence.owner()).isEqualTo("root");
		// one open at a time, and the same due time never opens twice
		assertThat(work(DUE.minus(Duration.ofMinutes(30))).opens()).isEmpty();
		assertThat(tournaments.openOccurrence(series.id(), DUE, ADMIN, null, DUE).reply()).isNull();

		enter(occurrence.id(), BOB, "bob/pc");
		enter(occurrence.id(), CAROL, "carol/pc");
		assertThat(work(DUE).starts()).containsExactly(new SeriesWork.Start(occurrence.id(), ADMIN.id()));
		assertOk(tournaments.start(occurrence.id(), ADMIN, DUE));

		// the next one opens once this one has started, 60 min before its own start
		assertThat(work(DUE.plusSeconds(5)).opens()).isEmpty();
		assertThat(work(NEXT_DUE.minus(Duration.ofMinutes(60))).opens())
			.containsExactly(new SeriesWork.Open(series.id(), NEXT_DUE, ADMIN.id(), null));
		SeriesView page = seriesView(series.id());
		assertThat(page.occurrences()).extracting(SeriesView.Occurrence::tournamentId).containsExactly(occurrence.id());
		// its start and end, so that the series page shows how long it took
		assertThat(page.occurrences().getFirst().startedAt()).isEqualTo(DUE);
		assertThat(page.occurrences().getFirst().endedAt()).isNull();
	}

	@Test
	void anOccurrenceWaitsForThePreviousOneOfItsSeries() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		SeriesView series = series(ADMIN, request("Daily"));
		UUID first = open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)))
			.id();
		enter(first, BOB, "bob/pc");
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, DUE));
		Instant opens = NEXT_DUE.minus(Duration.ofHours(1));
		UUID second = open(work(opens).opens().getFirst(), ADMIN, opens).id();
		enter(second, DAVE, "dave/pc");

		assertThat(work(NEXT_DUE).starts()).isEmpty();
		assertThat(view(tournaments.view(second)).start().waitingReason())
			.isEqualTo("the previous tournament Daily 2026-12-14 is still running");

		// an occurrence keeps its start time through an edit, and cannot lose it
		assertOk(tournaments.update(second, settings("Daily 2026-12-15", 8), ADMIN, NEXT_DUE.plusSeconds(10), null));
		assertThat(view(tournaments.view(second)).settings().startsAt()).isEqualTo(NEXT_DUE);
		assertRefused(tournaments.clearStartsAt(second, ADMIN), 409);

		work(NEXT_DUE.plus(Duration.ofMinutes(31)));
		TournamentView cancelled = view(tournaments.view(second));
		assertThat(cancelled.status()).isEqualTo(TournamentStatus.CANCELLED);
		assertThat(cancelled.start().note()).isEqualTo("the previous tournament Daily 2026-12-14 is still running");
		assertThat(series.waitForPrevious()).isTrue();
	}

	@Test
	void aWaitingOccurrenceStartsAtTheFirstTickAfterThePreviousOneEnded() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		series(ADMIN, request("Daily"));
		UUID first = open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)))
			.id();
		enter(first, BOB, "bob/pc");
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, DUE));
		Instant opens = NEXT_DUE.minus(Duration.ofHours(1));
		UUID second = open(work(opens).opens().getFirst(), ADMIN, opens).id();
		enter(second, DAVE, "dave/pc");
		enter(second, ERIN, "erin/pc");
		assertThat(work(NEXT_DUE).starts()).isEmpty();
		assertThat(work(NEXT_DUE.plusSeconds(5)).starts()).isEmpty();

		assertOk(tournaments.cancel(first, ADMIN, NEXT_DUE.plusSeconds(7)));

		assertThat(work(NEXT_DUE.plusSeconds(10)).starts()).containsExactly(new SeriesWork.Start(second, ADMIN.id()));
	}

	@Test
	void withoutWaitingAnAdminsOccurrenceStartsNextToThePreviousOne() {
		connect("bob/pc", "carol/pc", "dave/pc", "erin/pc");
		SeriesView series = series(ADMIN, new SeriesRequest("Daily", settings("x", 2), daily(), 60, 30, false));
		UUID first = open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)))
			.id();
		enter(first, BOB, "bob/pc");
		enter(first, CAROL, "carol/pc");
		assertOk(tournaments.start(first, ADMIN, DUE));
		Instant opens = NEXT_DUE.minus(Duration.ofHours(1));
		UUID second = open(work(opens).opens().getFirst(), ADMIN, opens).id();

		assertThat(work(NEXT_DUE).starts()).containsExactly(new SeriesWork.Start(second, ADMIN.id()));
		assertThat(series.waitForPrevious()).isFalse();
	}

	@Test
	void aPausedSeriesOpensNothingAndResumesWithTheNextStartAhead() {
		SeriesView series = series(ADMIN, request("Daily"));
		assertOk(tournaments.pauseSeries(series.id(), true, ADMIN, T0));
		assertThat(work(DUE.minus(Duration.ofMinutes(30))).opens()).isEmpty();
		assertRefused(tournaments.pauseSeries(series.id(), true, BOB, T0), 403);

		Effects resumed = tournaments.pauseSeries(series.id(), false, ADMIN, DUE.plusSeconds(60));
		assertOk(resumed);

		// 20:00 passed while paused: not made up, not missed
		assertThat(work(DUE.plus(Duration.ofMinutes(5))).opens()).isEmpty();
		assertThat(seriesView(series.id()).occurrences()).isEmpty();
		assertThat(work(NEXT_DUE.minus(Duration.ofMinutes(60))).opens()).extracting(SeriesWork.Open::due)
			.containsExactly(NEXT_DUE);
	}

	@Test
	void aSkippedStartOpensNothingUntilTheSkipIsTakenBack() {
		SeriesView series = series(ADMIN, request("Daily"));
		assertRefused(tournaments.skip(series.id(), DUE.plusSeconds(1), true, ADMIN, T0), 400);
		assertOk(tournaments.skip(series.id(), DUE, true, ADMIN, T0));
		assertThat(seriesView(series.id()).upcoming().getFirst().skipped()).isTrue();
		assertThat(seriesView(series.id()).nextStart()).isEqualTo(NEXT_DUE);
		assertThat(work(DUE.minus(Duration.ofMinutes(30))).opens()).isEmpty();
		assertRefused(tournaments.skip(series.id(), DUE, false, ADMIN, DUE.minus(Duration.ofMinutes(30))), 409);

		assertOk(tournaments.skip(series.id(), NEXT_DUE, true, ADMIN, T0));
		assertOk(tournaments.skip(series.id(), NEXT_DUE, false, ADMIN, T0));
		assertThat(work(NEXT_DUE.minus(Duration.ofMinutes(60))).opens()).extracting(SeriesWork.Open::due)
			.containsExactly(NEXT_DUE);
	}

	@Test
	void skippingAnOpenOccurrenceCancelsIt() {
		SeriesView series = series(ADMIN, request("Daily"));
		UUID open = open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)))
			.id();

		assertOk(tournaments.skip(series.id(), DUE, true, ADMIN, DUE.minus(Duration.ofMinutes(10))));

		TournamentView cancelled = view(tournaments.view(open));
		assertThat(cancelled.status()).isEqualTo(TournamentStatus.CANCELLED);
		assertThat(cancelled.start().note()).isEqualTo("skipped by root");
	}

	@Test
	void aChangeAppliesToOccurrencesNotYetOpen() {
		SeriesView series = series(ADMIN, request("Daily"));
		UUID open = open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)))
			.id();

		assertOk(tournaments.updateSeries(series.id(), new SeriesRequest("Daily", settings("x", 5), daily(), 60, 30, null),
				ADMIN, DUE.minus(Duration.ofMinutes(50)), null));

		assertThat(view(tournaments.view(open)).settings().openSlots()).isEqualTo(2);
		tournaments.delete(open, ADMIN);
		Instant opens = NEXT_DUE.minus(Duration.ofHours(1));
		assertThat(open(work(opens).opens().getFirst(), ADMIN, opens).settings().openSlots()).isEqualTo(5);
	}

	@Test
	void anEndedSeriesOpensNothingAndOnlyOneWithoutOccurrencesIsDeleted() {
		SeriesView used = series(ADMIN, request("Daily"));
		open(work(DUE.minus(Duration.ofHours(1))).opens().getFirst(), ADMIN, DUE.minus(Duration.ofHours(1)));
		SeriesView unused = series(ADMIN, request("Weekly"));

		assertRefused(tournaments.deleteSeries(used.id(), ADMIN), 409);
		assertOk(tournaments.deleteSeries(unused.id(), ADMIN));
		assertOk(tournaments.endSeries(used.id(), ADMIN, DUE));

		assertThat(work(NEXT_DUE.minus(Duration.ofMinutes(10))).opens()).isEmpty();
		assertThat(seriesView(used.id()).state()).isEqualTo(Series.State.ENDED);
	}

	@Test
	void aNewSeriesGivesItsOccurrencesTheDefaultChoiceAndAChangeWithoutItKeepsIt() {
		SeriesView series = series(ADMIN, request("Daily"));
		assertThat(series.settings().engineJoin()).containsExactlyElementsOf(EngineJoin.DEFAULT);

		Effects opened = tournaments.openOccurrence(series.id(), DUE, ADMIN, null, DUE.minus(Duration.ofHours(1)));

		assertThat(opened.writes).filteredOn(Effects.SaveTournament.class::isInstance)
			.map(write -> ((Effects.SaveTournament) write).tournament().settings().engineJoins())
			.isNotEmpty()
			.allSatisfy(join -> assertThat(join).containsExactlyElementsOf(EngineJoin.DEFAULT));
		// a change that says nothing on it keeps it (F41)
		List<EngineJoin> mine = List.of(EngineJoin.OTHER_CLIENTS, EngineJoin.OTHER_USERS);
		assertOk(tournaments.updateSeries(series.id(), new SeriesRequest("Daily",
				settings("x", 2).withEngineJoin(mine), daily(), 60, 30, null), ADMIN, T0, null));
		Effects kept = tournaments.updateSeries(series.id(),
				new SeriesRequest("Daily", settings("x", 3), daily(), 60, 30, null), ADMIN, T0, null);
		assertThat(((SeriesView) kept.reply()).settings().engineJoin()).containsExactlyElementsOf(mine);
		// the choice binds only auto-join: an engine slot of the owner and open slots without other users stay possible
		SeriesRequest withSlot = new SeriesRequest("Mine", new TournamentSettings("x", null, null, null, null, null, null,
				List.of(new Slot(null, new Slot.EngineRef("root/pc", "sf"), null)), 2, null, null), daily(), 60, 30, null);
		assertOk(tournaments.createSeries(withSlot, ADMIN, 0, T0, null));
		assertOk(tournaments.updateSeries(series.id(), new SeriesRequest("Daily",
				settings("x", 2).withEngineJoin(List.of(EngineJoin.SAME_CLIENT)), daily(), 60, 30, null), ADMIN, T0, null));
	}

	@Test
	void afterADowntimeOldStartsAreMissedAndARestartNeverOpensOneTwice() {
		SeriesView series = series(ADMIN, request("Daily"));
		Effects opened = tournaments.openOccurrence(series.id(), DUE, ADMIN, null, DUE.minus(Duration.ofHours(1)));
		var stored = new java.util.ArrayList<SeriesDue>();
		var storedTournaments = new java.util.ArrayList<Tournament>();
		opened.writes.forEach(write -> {
			if (write instanceof Effects.SaveDue(SeriesDue due)) {
				stored.add(due);
			}
			if (write instanceof Effects.SaveTournament(Tournament tournament)) {
				storedTournaments.add(tournament);
			}
		});
		assertThat(stored).extracting(SeriesDue::state).containsExactly(SeriesDue.State.OPENED);
		Series kept = new Series(series.id(), ADMIN.id(), "root", series.name(), series.settings(), series.rule(), 60, 30,
				true, Series.State.ACTIVE, T0, T0, T0);

		var restarted = new Tournaments(storedTournaments, PROPERTIES, UUID::randomUUID, new Effects());
		restarted.restoreSeries(List.of(kept), stored);

		// down from 19:30 until two days later at 21:00: the open one is cancelled, the start between is missed
		Instant back = NEXT_DUE.plus(Duration.ofDays(1)).plus(Duration.ofHours(1));
		SeriesWork work = (SeriesWork) restarted.seriesWork(back).reply();
		assertThat(work.opens()).isEmpty();
		TournamentView cancelled = (TournamentView) restarted.view(storedTournaments.getFirst().id()).reply();
		assertThat(cancelled.status()).isEqualTo(TournamentStatus.CANCELLED);
		assertThat(cancelled.start().note()).isEqualTo("the server was down at the start time");
		SeriesView page = (SeriesView) restarted.seriesOne(series.id(), ADMIN, true, back).reply();
		assertThat(page.occurrences()).extracting(SeriesView.Occurrence::state)
			.containsExactly(SeriesDue.State.MISSED, SeriesDue.State.MISSED, SeriesDue.State.OPENED);
	}

	@Test
	void aSeriesIsSeenAsItsOccurrencesWouldBe() {
		var hidden = new TournamentSettings("x", null, null, null, null, null, Visibility.PARTICIPANTS, List.of(), 0,
				null, null);
		SeriesView series = series(ADMIN, new SeriesRequest("Private", hidden, daily(), 60, 30, null));

		assertRefused(tournaments.seriesOne(series.id(), BOB, true, T0), 404);
		assertOk(tournaments.seriesOne(series.id(), ADMIN, true, T0));
		assertThat(seriesView(series.id()).warning()).contains("Nobody can join");
	}

	private SeriesWork work(Instant now) {
		return (SeriesWork) tournaments.seriesWork(now).reply();
	}

	private TournamentView open(SeriesWork.Open open, Account owner, Instant now) {
		return view(tournaments.openOccurrence(open.seriesId(), open.due(), owner, null, now));
	}

	private SeriesView series(Account owner, SeriesRequest request) {
		Effects created = tournaments.createSeries(request, owner, 1, T0, null);
		assertOk(created);
		return (SeriesView) created.reply();
	}

	private SeriesView seriesView(UUID id) {
		Effects found = tournaments.seriesOne(id, ADMIN, true, T0);
		assertOk(found);
		return (SeriesView) found.reply();
	}

	private static SeriesRequest request(String name) {
		return new SeriesRequest(name, settings("ignored", 2), daily(), null, null, null);
	}

	private static SeriesRule daily() {
		return new SeriesRule(List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun"), List.of("20:00"),
				"Europe/Zurich", "2026-12-14", null);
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
		assertThat(effects.failure()).as("no failure").isNull();
	}

	private static void assertRefused(Effects effects, int status) {
		assertThat(effects.failure()).as("a failure").isNotNull();
		assertThat(effects.failure().status()).as(effects.failure().reason()).isEqualTo(status);
	}
}
