package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Several back-to-back series take turns in a rotation (F52, ADR 0068). */
class RotationTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-26T06:00:00Z");

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private static final Account OTHER_ADMIN = new Account(UUID.randomUUID(), "toor", "toor@example.org", true);

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()),
			new Effects());

	private final Clients clients = new Clients();

	/** What a restarted server would load, from the writes seen so far. */
	private final Map<UUID, Tournament> storedTournaments = new LinkedHashMap<>();

	private final Map<UUID, Series> storedSeries = new LinkedHashMap<>();

	private final Map<UUID, Rotation> storedRotations = new LinkedHashMap<>();

	private final List<SeriesDue> storedDues = new ArrayList<>();

	/** The scheduler's clock, moved on by {@link #tick}. */
	private Instant now = T0;

	private UUID chess960;

	private UUID unbalanced;

	private UUID swiss;

	private UUID book;

	@BeforeEach
	void fourSeries() {
		for (String name : List.of("bob/pc", "carol/pc")) {
			clients.connect(name, Fakes.limits(64, 64), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		chess960 = series("960", ADMIN);
		unbalanced = series("Unbalanced", ADMIN);
		swiss = series("Swiss", ADMIN);
		book = series("Book", ADMIN);
	}

	@Test
	void theMembersTakeTurnsWithTheirOwnNamesAndNumbers() {
		create(request(chess960, unbalanced, swiss, book));

		var played = new ArrayList<String>();
		for (int turn = 0; turn < 6; turn++) {
			played.add(playOne());
		}

		assertThat(played).containsExactly("960 #1", "Unbalanced #1", "Swiss #1", "Book #1", "960 #2", "Unbalanced #2");
	}

	@Test
	void theNextOpensWhenOneStartsAndStartsAfterItsEndAndTheBreak() {
		create(with(request(chess960, unbalanced), 3, 10));
		tick();
		TournamentView first = open("960 #1");
		assertThat(first.settings().startsAt()).isEqualTo(now.plus(Duration.ofMinutes(5)));
		assertThat(first.start().rotationName()).isEqualTo("Mix");
		enterBoth(first.id());
		pass(Duration.ofMinutes(5));
		assertThat(running()).containsExactly("960 #1");

		tick();
		TournamentView second = open("Unbalanced #1");
		assertThat(second.settings().startsAt()).isNull();
		assertThat(second.start().afterName()).isEqualTo("960 #1");
		assertThat(second.start().breakMinutes()).isEqualTo(3);
		enterBoth(second.id());
		pass(Duration.ofHours(1));
		assertThat(running()).containsExactly("960 #1");

		end(first.id());
		Instant ended = now;
		assertThat(open("Unbalanced #1").start().startsAt()).isEqualTo(ended.plus(Duration.ofMinutes(3)));
		pass(Duration.ofMinutes(2));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(1));
		assertThat(running()).containsExactly("Unbalanced #1");
	}

	@Test
	void aDeletedRunningTournamentLetsTheNextStart() {
		create(request(chess960, unbalanced));
		startFirst();
		tick();
		enterBoth(open("Unbalanced #1").id());
		delete(find("960 #1").id());
		tick();
		assertThat(running()).containsExactly("Unbalanced #1");
	}

	@Test
	void aMemberWithoutTheTickIsLeftOutAndComesBackAtItsPlace() {
		RotationView rotation = create(request(chess960, unbalanced, swiss, book));
		playOne();
		playOne();
		assertThat(openNames()).containsExactly("Swiss #1");

		// nobody has entered, so the open one goes at once
		update(rotation.id(), members(Map.of(swiss, false)));
		tick();
		assertThat(openNames()).containsExactly("Book #1");
		assertThat(playOne()).isEqualTo("Book #1");
		assertThat(playOne()).isEqualTo("960 #2");
		assertThat(playOne()).isEqualTo("Unbalanced #2");
		assertThat(openNames()).containsExactly("Book #2");

		update(rotation.id(), members(Map.of()));
		tick();
		assertThat(openNames()).containsExactly("Swiss #2");
	}

	@Test
	void aChangeReplacesAnOpenOneWithoutEntriesButPlaysOneWithEntriesFirst() {
		RotationView rotation = create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		assertThat(openNames()).containsExactly("Unbalanced #1");

		update(rotation.id(), request(chess960, swiss, unbalanced));
		assertThat(find("Unbalanced #1").note()).isEqualTo(Tournaments.ROTATION_CHANGED);
		assertThat(running()).containsExactly("960 #1");
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");

		enterBoth(open("Swiss #1").id());
		update(rotation.id(), request(chess960, unbalanced, swiss));
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");
		assertThat(view(rotation.id()).next()).isEqualTo(unbalanced);
		end(find("960 #1").id());
		tick();
		tick();
		assertThat(running()).containsExactly("Swiss #1");
		assertThat(openNames()).containsExactly("Unbalanced #2");
	}

	@Test
	void aChangeOfOtherSettingsKeepsTheOpenOne() {
		RotationView rotation = create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		assertOk(run(tournaments.playNext(rotation.id(), swiss, ADMIN, now)));
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");

		update(rotation.id(), with(request(chess960, unbalanced, swiss), 7, null));
		tick();

		assertThat(openNames()).containsExactly("Swiss #1");
		assertThat(view(rotation.id()).breakMinutes()).isEqualTo(7);
		assertThat(view(rotation.id()).passOverMinutes()).isNull();
	}

	@Test
	void playNextPutsAMemberForwardAndTheOrderGoesOnFromThere() {
		RotationView rotation = create(request(chess960, unbalanced, swiss, book));
		startFirst();
		tick();
		assertThat(openNames()).containsExactly("Unbalanced #1");

		assertOk(run(tournaments.playNext(rotation.id(), swiss, ADMIN, now)));
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");
		end(find("960 #1").id());
		assertThat(playOne()).isEqualTo("Swiss #1");
		assertThat(playOne()).isEqualTo("Book #1");

		assertRefused(tournaments.playNext(rotation.id(), UUID.randomUUID(), ADMIN, now), 400);
	}

	@Test
	void oneThatCannotStartIsPassedOverAndTriedFirstAfterwards() {
		create(request(chess960, unbalanced, swiss));
		tick();
		UUID waiting = open("960 #1").id();
		pass(Duration.ofMinutes(5));
		assertThat(find("960 #1").status()).isEqualTo(TournamentStatus.REGISTERING);
		pass(Duration.ofMinutes(9));
		assertThat(openNames()).containsExactly("960 #1");

		pass(Duration.ofMinutes(2));
		assertThat(openNames()).containsExactly("960 #1", "Unbalanced #1");
		enterBoth(open("Unbalanced #1").id());
		pass(Duration.ofMinutes(6));
		assertThat(running()).containsExactly("Unbalanced #1");
		// the one passed over does not count as the next one
		assertThat(openNames()).containsExactly("960 #1", "Swiss #1");

		enterBoth(waiting);
		enterBoth(open("Swiss #1").id());
		end(find("Unbalanced #1").id());
		tick();
		assertThat(running()).containsExactly("960 #1");
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");
	}

	@Test
	void withoutEnginesEachMemberWaitsWithOneOpenTournamentAndNoneIsCancelled() {
		create(with(request(chess960, unbalanced, swiss), 0, 0));

		pass(Duration.ofHours(3));

		assertThat(openNames()).containsExactlyInAnyOrder("960 #1", "Unbalanced #1", "Swiss #1");
		assertThat(all()).hasSize(3);
	}

	@Test
	void withoutALimitOneThatCannotStartHoldsUpTheOthers() {
		create(with(request(chess960, unbalanced), 0, null));

		pass(Duration.ofHours(3));

		assertThat(openNames()).containsExactly("960 #1");
	}

	@Test
	void waitingForARunningOneDoesNotCountTowardsPassingOver() {
		create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		pass(Duration.ofHours(2));

		assertThat(openNames()).containsExactly("Unbalanced #1");
	}

	/** Peter's four series on 2026-12-26: one plays and has its next one open, the others are paused. */
	@Test
	void anActiveSeriesWithARunningAndAnOpenTournamentJoins() {
		resume(unbalanced);
		tick();
		UUID running = open("Unbalanced #1").id();
		enterBoth(running);
		pass(Duration.ofMinutes(60));
		tick();
		assertThat(running()).containsExactly("Unbalanced #1");
		assertThat(openNames()).containsExactly("Unbalanced #2");

		create(request(chess960, unbalanced, swiss, book));

		assertThat(seriesView(unbalanced).state()).isEqualTo(Series.State.PAUSED);
		assertThat(seriesView(unbalanced).rotation().name()).isEqualTo("Mix");
		assertThat(find("Unbalanced #2").status()).isEqualTo(TournamentStatus.CANCELLED);
		tick();
		assertThat(open("960 #1").start().afterName()).isEqualTo("Unbalanced #1");
		enterBoth(open("960 #1").id());
		end(running);
		tick();
		assertThat(running()).containsExactly("960 #1");
		tick();
		assertThat(openNames()).containsExactly("Unbalanced #3");
	}

	@Test
	void aFirstStartHoldsTheFirstOneAlsoWhileAMemberRuns() {
		Instant first = T0.plus(Duration.ofHours(4));
		create(new RotationRequest("Mix", List.of(member(chess960), member(unbalanced)), unbalanced, first, null, 0, 10,
				30));
		pass(Duration.ofHours(3));
		assertThat(openNames()).isEmpty();
		pass(Duration.ofMinutes(31));
		assertThat(open("Unbalanced #1").settings().startsAt()).isEqualTo(first);
		enterBoth(open("Unbalanced #1").id());
		pass(Duration.ofMinutes(28));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(2));
		assertThat(running()).containsExactly("Unbalanced #1");
	}

	@Test
	void theFirstCanFollowARunningTournament() {
		UUID evening = view(run(tournaments.create(settings("Evening"), ADMIN, now))).id();
		enterBoth(evening);
		assertOk(run(tournaments.start(evening, ADMIN, now)));
		create(new RotationRequest("Mix", List.of(member(chess960), member(unbalanced)), null, null, evening, 0, 10, 5));
		tick();
		assertThat(open("960 #1").start().afterName()).isEqualTo("Evening");
		enterBoth(open("960 #1").id());
		end(evening);
		tick();
		assertThat(running()).containsExactly("960 #1");
	}

	@Test
	void aSeriesInARotationKeepsItsScheduleAndLeavesPaused() {
		RotationView rotation = create(request(chess960, unbalanced, swiss));
		assertRefused(tournaments.pauseSeries(swiss, false, ADMIN, now), 409);
		SeriesView before = seriesView(swiss);
		var sameRule = new SeriesRequest("Swiss", settings("x"), before.rule(), 60, 30, true);
		assertOk(run(tournaments.updateSeries(swiss, sameRule, ADMIN, now, null)));
		var otherRule = new SeriesRequest("Swiss",
				settings("x"), SeriesRule.ofBackToBack(T0.plus(Duration.ofDays(1)), null, 9, "Europe/Zurich", null), 60, 30,
				true);
		assertRefused(tournaments.updateSeries(swiss, otherRule, ADMIN, now, null), 409);

		update(rotation.id(), request(chess960, unbalanced));

		assertThat(seriesView(swiss).rotation()).isNull();
		assertThat(seriesView(swiss).state()).isEqualTo(Series.State.PAUSED);
		assertOk(run(tournaments.pauseSeries(swiss, false, ADMIN, now)));
	}

	@Test
	void endFreesTheSeriesAndTheOpenOneStillStarts() {
		RotationView rotation = create(request(chess960, unbalanced));
		startFirst();
		tick();
		enterBoth(open("Unbalanced #1").id());

		assertOk(run(tournaments.endRotation(rotation.id(), ADMIN, now)));

		assertThat(seriesView(chess960).rotation()).isNull();
		assertThat(seriesView(chess960).state()).isEqualTo(Series.State.PAUSED);
		pass(Duration.ofMinutes(10));
		assertThat(running()).containsExactly("960 #1");
		end(find("960 #1").id());
		tick();
		assertThat(running()).containsExactly("Unbalanced #1");
		pass(Duration.ofMinutes(10));
		assertThat(openNames()).isEmpty();
		assertRefused(tournaments.pauseRotation(rotation.id(), false, ADMIN, now), 409);
		assertRefused(tournaments.updateRotation(rotation.id(), request(chess960, unbalanced), ADMIN, now), 409);
		// free for another one
		assertOk(run(tournaments.createRotation(request(chess960, unbalanced), ADMIN, 0, now)));
	}

	@Test
	void anEndedOrDeletedMemberLeavesTheRotation() {
		RotationView rotation = create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		assertThat(openNames()).containsExactly("Unbalanced #1");

		assertOk(run(tournaments.endSeries(unbalanced, ADMIN, now)));
		tick();
		assertThat(openNames()).containsExactly("Swiss #1");
		assertThat(view(rotation.id()).members()).extracting(RotationView.Member::seriesId)
			.containsExactly(chess960, swiss);
	}

	@Test
	void pauseKeepsTheTurn() {
		RotationView rotation = create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		enterBoth(open("Unbalanced #1").id());
		assertOk(run(tournaments.pauseRotation(rotation.id(), true, ADMIN, now)));
		end(find("960 #1").id());
		pass(Duration.ofMinutes(1));
		assertThat(running()).containsExactly("Unbalanced #1");
		assertThat(openNames()).isEmpty();
		end(find("Unbalanced #1").id());

		assertOk(run(tournaments.pauseRotation(rotation.id(), false, ADMIN, now)));
		tick();
		assertThat(open("Swiss #1").settings().startsAt()).isEqualTo(now.plus(Duration.ofMinutes(5)));
	}

	@Test
	void aRestartKeepsTheTurnAndOpensNothingTwice() {
		create(request(chess960, unbalanced, swiss));
		startFirst();
		tick();
		assertThat(openNames()).containsExactly("Unbalanced #1");
		int before = storedTournaments.size();

		tournaments = new Tournaments(List.copyOf(storedTournaments.values()), PROPERTIES,
				() -> new UUID(0, ids.incrementAndGet()), new Effects());
		tournaments.restoreSeries(List.copyOf(storedSeries.values()), storedDues);
		tournaments.restoreRotations(List.copyOf(storedRotations.values()));
		tournaments.lobby(clients.lobby(), now);
		pass(Duration.ofMinutes(1));

		assertThat(storedTournaments).hasSize(before);
		enterBoth(open("Unbalanced #1").id());
		end(find("960 #1").id());
		tick();
		tick();
		assertThat(running()).containsExactly("Unbalanced #1");
		assertThat(openNames()).containsExactly("Swiss #1");
	}

	@Test
	void aPausedRunningTournamentHoldsUpTheNext() {
		create(request(chess960, unbalanced));
		startFirst();
		tick();
		enterBoth(open("Unbalanced #1").id());
		assertOk(run(tournaments.pause(find("960 #1").id(), PauseMode.FREEZE, ADMIN, now)));

		pass(Duration.ofHours(1));

		assertThat(running()).containsExactly("960 #1");
	}

	@Test
	void aUsersRotationGoesOnToo() {
		UUID first = series("Alice's 960", ALICE);
		UUID second = series("Alice's Swiss", ALICE);
		assertRefused(tournaments.createRotation(request(first, second), ALICE, 0, now), 403);
		assertOk(run(tournaments.createRotation(request(first, second), ALICE, 2, now)));

		assertThat(playOne()).isEqualTo("Alice's 960 #1");
		assertThat(playOne()).isEqualTo("Alice's Swiss #1");
		assertThat(playOne()).isEqualTo("Alice's 960 #2");
	}

	@Test
	void anotherTournamentOfTheOwnerDoesNotPassMembersOver() {
		UUID first = series("Alice's 960", ALICE);
		UUID second = series("Alice's Swiss", ALICE);
		UUID own = aliceRuns();
		assertOk(run(tournaments.createRotation(with(request(first, second), 30, 10), ALICE, 2, now)));

		pass(Duration.ofMinutes(60));
		assertThat(openNames()).containsExactly("Alice's 960 #1");
		assertThat(find("Alice's 960 #1").queued()).isTrue();

		enterBoth(find("Alice's 960 #1").id());
		queued(run(tournaments.cancel(own, ALICE, now)));
		assertThat(running()).containsExactly("Alice's 960 #1");
	}

	@Test
	void theQueueOfItsOwnerDoesNotCutTheBreakShort() {
		UUID first = series("Alice's 960", ALICE);
		UUID second = series("Alice's Swiss", ALICE);
		assertOk(run(tournaments.createRotation(with(request(first, second), 30, 10), ALICE, 2, now)));
		assertThat(playOne()).isEqualTo("Alice's 960 #1");
		UUID own = aliceRuns();
		UUID next = find("Alice's Swiss #1").id();
		enterBoth(next);
		assertOk(run(tournaments.queue(next, ALICE, now)));

		queued(run(tournaments.cancel(own, ALICE, now)));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(28));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(3));
		assertThat(running()).containsExactly("Alice's Swiss #1");
	}

	/** A tournament of Alice's own, outside the rotation, that runs. */
	private UUID aliceRuns() {
		UUID own = view(run(tournaments.create(settings("Own"), ALICE, now))).id();
		enterBoth(own);
		assertOk(run(tournaments.start(own, ALICE, now)));
		return own;
	}

	/** Starts what the end of a tournament lets start from its owner's queue, as the director does. */
	private void queued(Effects effects) {
		effects.queuedStarts.forEach(id -> run(tournaments.startQueued(id, now, null, List.of())));
	}

	@Test
	void aMovedFirstStartMovesTheOpenOne() {
		RotationView rotation = create(firstStart(T0.plus(Duration.ofHours(1)), 120, chess960, unbalanced));
		tick();
		enterBoth(open("960 #1").id());

		Instant later = T0.plus(Duration.ofHours(3));
		update(rotation.id(), firstStart(later, 120, chess960, unbalanced));
		assertThat(open("960 #1").start().startsAt()).isEqualTo(later);
		pass(Duration.ofMinutes(170));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(12));
		assertThat(running()).containsExactly("960 #1");
	}

	@Test
	void anOpenTournamentTakenInStartsWhenTheRotationSays() {
		resume(unbalanced);
		tick();
		UUID taken = open("Unbalanced #1").id();
		enterBoth(taken);

		create(firstStart(T0.plus(Duration.ofHours(5)), 5, unbalanced, chess960));

		pass(Duration.ofMinutes(290));
		assertThat(running()).isEmpty();
		pass(Duration.ofMinutes(12));
		assertThat(running()).containsExactly("Unbalanced #1");
	}

	@Test
	void aTournamentTakenInWithAFarStartDoesNotHoldUpTheRotation() {
		UUID far = ((SeriesView) run(tournaments.createSeries(new SeriesRequest("Far", settings("x"),
				SeriesRule.ofBackToBack(T0.plus(Duration.ofDays(3)), null, 0, "Europe/Zurich", null), 10_080, 30, true),
				ADMIN, 0, now, null)).reply()).id();
		tick();
		enterBoth(open("Far #1").id());

		create(request(far, chess960));

		pass(Duration.ofMinutes(6));
		assertThat(running()).containsExactly("Far #1");
	}

	@Test
	void aSeriesPutForwardStaysNextAfterAnotherChange() {
		RotationView rotation = create(request(chess960, unbalanced, swiss, book));
		startFirst();
		tick();
		enterBoth(open("Unbalanced #1").id());
		assertOk(run(tournaments.playNext(rotation.id(), book, ADMIN, now)));

		update(rotation.id(), members(Map.of(chess960, false)));

		assertThat(view(rotation.id()).next()).isEqualTo(book);
	}

	@Test
	void theOrderGoesOnAfterASeriesThatStopsTakingPartNotBackToOnePassedOver() {
		RotationView rotation = create(request(chess960, unbalanced, swiss, book));
		startFirst();
		tick();
		end(find("960 #1").id());
		pass(Duration.ofMinutes(12));
		assertThat(openNames()).containsExactly("Unbalanced #1", "Swiss #1");

		update(rotation.id(), members(Map.of(swiss, false)));
		tick();

		assertThat(openNames()).containsExactly("Unbalanced #1", "Book #1");
	}

	@Test
	void theOpenOneNamesTheTournamentOutsideTheRotationThatItWaitsFor() {
		UUID other = view(run(tournaments.create(settings("Other"), ADMIN, now))).id();
		enterBoth(other);
		assertOk(run(tournaments.start(other, ADMIN, now)));
		RotationView rotation = create(new RotationRequest("Mix", List.of(member(chess960), member(unbalanced)), null,
				null, other, 0, 10, 5));
		tick();

		assertThat(view(rotation.id()).running()).isEmpty();
		assertThat(view(rotation.id()).open()).singleElement().satisfies(open -> {
			assertThat(open.waits()).isTrue();
			assertThat(open.after()).isEqualTo("Other");
		});
	}

	private static RotationRequest firstStart(Instant first, int opensBefore, UUID... series) {
		return new RotationRequest("Mix", List.of(series).stream().map(RotationTests::member).toList(), null, first,
				null, 0, 10, opensBefore);
	}

	@Test
	void aRequestIsChecked() {
		assertRefused(tournaments.createRotation(request(chess960, unbalanced), null, 0, now), 401);
		assertRefused(tournaments.createRotation(request(chess960), ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(request(chess960, chess960), ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(request(chess960, UUID.randomUUID()), ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(request(chess960, unbalanced), OTHER_ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(with(request(chess960, unbalanced), 31, 10), ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(with(request(chess960, unbalanced), 0, 61), ADMIN, 0, now), 400);
		assertRefused(tournaments.createRotation(new RotationRequest("Mix", null, null, null, null, 0, 10, 5), ADMIN, 0,
				now), 400);
		assertRefused(tournaments.createRotation(new RotationRequest("Mix", List.of(member(chess960), member(swiss)),
				unbalanced, null, null, 0, 10, 5), ADMIN, 0, now), 400);
		var daily = new SeriesRule(List.of("mon"), List.of("20:00"), "Europe/Zurich", "2026-12-26", null);
		UUID timed = ((SeriesView) run(tournaments.createSeries(new SeriesRequest("Daily", settings("x"), daily, 60, 30,
				true), ADMIN, 0, now, null)).reply()).id();
		assertRefused(tournaments.createRotation(request(chess960, timed), ADMIN, 0, now), 400);

		RotationView rotation = create(request(chess960, unbalanced));
		var taken = new RotationRequest("Other", List.of(member(unbalanced), member(swiss)), null, null, null, 0, 10, 5);
		assertRefused(tournaments.createRotation(taken, ADMIN, 0, now), 409);
		assertRefused(tournaments.createRotation(request(swiss, book), ADMIN, 0, now), 400);
		assertRefused(tournaments.updateRotation(rotation.id(), request(swiss, book), BOB, now), 403);
		assertRefused(tournaments.updateRotation(UUID.randomUUID(), request(swiss, book), ADMIN, now), 404);
	}

	@Test
	void aBlockedOwnersRotationIsPausedAndAClosedOnesEnds() {
		RotationView rotation = create(request(chess960, unbalanced));

		run(tournaments.leave(ADMIN.id(), "root", false, now));
		assertThat(view(rotation.id()).state()).isEqualTo(Series.State.PAUSED);

		run(tournaments.leave(ADMIN.id(), "root", true, now));
		assertThat(view(rotation.id()).state()).isEqualTo(Series.State.ENDED);
		assertThat(view(rotation.id()).owner()).isNull();
	}

	@Test
	void whoMayNotSeeASeriesDoesNotLearnItsName() {
		UUID hidden = ((SeriesView) run(tournaments.createSeries(new SeriesRequest("Hidden",
				new TournamentSettings("x", null, null, null, null, null, Visibility.USERS, List.of(), 2, null,
						null),
				rule(), 60, 30, true), ADMIN, 0, now, null)).reply())
			.id();
		RotationView rotation = create(request(hidden, unbalanced));
		startFirst();
		tick();

		RotationView seen = (RotationView) tournaments.rotationOne(rotation.id(), null, true).reply();
		assertThat(seen.members()).extracting(RotationView.Member::name).containsExactly("Unbalanced");
		assertThat(seen.running()).isEmpty();
		assertThat(open("Unbalanced #1").start().afterName()).isNull();
		assertThat(((SeriesView) tournaments.seriesOne(unbalanced, null, true, now).reply()).upcoming()).singleElement()
			.satisfies(upcoming -> assertThat(upcoming.after()).isNull());
	}

	/** Lets the scheduler run once, 5 s later, as {@link SeriesScheduler} does. */
	private void tick() {
		now = now.plusSeconds(5);
		SeriesWork work = (SeriesWork) run(tournaments.seriesWork(now)).reply();
		for (SeriesWork.Open open : work.opens()) {
			run(tournaments.openOccurrence(open.seriesId(), open.due(), owner(open.ownerId()), null, now));
		}
		assertThat(work.starts()).hasSizeLessThanOrEqualTo(1);
		for (SeriesWork.Start start : work.starts()) {
			Effects started = run(tournaments.start(start.tournamentId(), owner(start.ownerId()), now));
			if (started.failure() != null) {
				run(tournaments.startRefused(start.tournamentId(), started.failure().reason(),
						owner(start.ownerId()).admin(), now));
			}
		}
	}

	private static Account owner(UUID id) {
		return ALICE.id().equals(id) ? ALICE : ADMIN;
	}

	private void pass(Duration time) {
		Instant until = now.plus(time);
		while (now.isBefore(until)) {
			tick();
		}
	}

	/** Lets the next tournament start with two entries, then the one after it open, and ends it; its name. */
	private String playOne() {
		if (openNames().isEmpty()) {
			tick();
		}
		String name = openNames().getFirst();
		enterBoth(find(name).id());
		pass(Duration.ofMinutes(6));
		assertThat(running()).containsExactly(name);
		end(find(name).id());
		return name;
	}

	private void startFirst() {
		tick();
		enterBoth(find(openNames().getFirst()).id());
		pass(Duration.ofMinutes(5));
		assertThat(running()).hasSize(1);
	}

	private void enterBoth(UUID id) {
		assertOk(run(tournaments.enter(id, BOB, "open", "bob/pc", "engine", now)));
		assertOk(run(tournaments.enter(id, CAROL, "open", "carol/pc", "engine", now)));
	}

	private void end(UUID id) {
		assertOk(run(tournaments.cancel(id, ADMIN, now)));
	}

	private void delete(UUID id) {
		assertOk(run(tournaments.delete(id, ADMIN)));
	}

	/** Keeps what the effects store, as the database does. */
	private Effects run(Effects effects) {
		for (Effects.Write write : effects.writes) {
			switch (write) {
				case Effects.SaveTournament(Tournament tournament) -> storedTournaments.put(tournament.id(), tournament);
				case Effects.DeleteTournament(UUID id) -> storedTournaments.remove(id);
				case Effects.SaveSeries(Series each) -> storedSeries.put(each.id(), each);
				case Effects.SaveRotation(Rotation rotation) -> storedRotations.put(rotation.id(), rotation);
				case Effects.SaveDue(SeriesDue due) -> storedDues.add(due);
				default -> {
				}
			}
		}
		return effects;
	}

	private List<Tournament> all() {
		return List.copyOf(storedTournaments.values());
	}

	private Tournament find(String name) {
		return all().stream().filter(each -> each.settings().name().equals(name)).findFirst().orElseThrow();
	}

	private List<String> names(TournamentStatus status) {
		return all().stream().filter(each -> each.status() == status).map(each -> each.settings().name()).toList();
	}

	private List<String> running() {
		return names(TournamentStatus.RUNNING);
	}

	private List<String> openNames() {
		return names(TournamentStatus.REGISTERING);
	}

	private TournamentView open(String name) {
		assertThat(openNames()).contains(name);
		return view(tournaments.view(find(name).id()));
	}

	private RotationView create(RotationRequest request) {
		Effects created = run(tournaments.createRotation(request, ADMIN, 0, now));
		assertOk(created);
		return (RotationView) created.reply();
	}

	private void update(UUID id, RotationRequest request) {
		assertOk(run(tournaments.updateRotation(id, request, ADMIN, now)));
	}

	private RotationView view(UUID rotation) {
		return (RotationView) tournaments.rotationOne(rotation, ADMIN, true).reply();
	}

	private SeriesView seriesView(UUID id) {
		return (SeriesView) tournaments.seriesOne(id, ADMIN, true, now).reply();
	}

	private RotationRequest members(Map<UUID, Boolean> active) {
		return new RotationRequest("Mix", List.of(chess960, unbalanced, swiss, book).stream()
			.map(id -> new RotationRequest.Member(id, active.get(id))).toList(), null, null, null, 0, 10, 5);
	}

	private static RotationRequest.Member member(UUID series) {
		return new RotationRequest.Member(series, null);
	}

	private static RotationRequest request(UUID... series) {
		return new RotationRequest("Mix", List.of(series).stream().map(RotationTests::member).toList(), null, null, null,
				0, 10, 5);
	}

	private static RotationRequest with(RotationRequest request, int breakMinutes, Integer passOver) {
		return new RotationRequest(request.name(), request.members(), null, null, null, breakMinutes, passOver, 5);
	}

	/** A back-to-back series, paused. */
	private UUID series(String name, Account owner) {
		Effects created = run(tournaments.createSeries(new SeriesRequest(name, settings("ignored"), rule(), 60, 30, true),
				owner, 2, T0, null));
		assertOk(created);
		UUID id = ((SeriesView) created.reply()).id();
		assertOk(run(tournaments.pauseSeries(id, true, owner, T0)));
		return id;
	}

	private void resume(UUID id) {
		assertOk(run(tournaments.pauseSeries(id, false, ADMIN, now)));
	}

	private static SeriesRule rule() {
		return SeriesRule.ofBackToBack(T0.plus(Duration.ofMinutes(1)), null, 0, "Europe/Zurich", null);
	}

	private static TournamentSettings settings(String name) {
		return new TournamentSettings(name, null, null, null, null, null, null, List.of(), 2, null, null);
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
