package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.UserTournaments.UserFootprint;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** What closing or blocking an account does to the tournaments and series (F42), on the state machine. */
class UsersLeaveTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Account DAVE = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void closingWithdrawsRunningEntriesDeletesUnstartedTournamentsAndLeavesTheRunningOnesWithoutOwner() {
		connect("alice/pc", "bob/pc", "carol/pc", "dave/pc");
		// alice's running tournament, with bob and carol
		UUID alicesRunning = create(ALICE, settings("Alice's running", List.of(), 2));
		enter(alicesRunning, BOB, "open", "bob/pc");
		enter(alicesRunning, CAROL, "open", "carol/pc");
		assertOk(tournaments.start(alicesRunning, ALICE, T0));
		// alice plays in bob's running tournament
		UUID bobsRunning = create(BOB, settings("Bob's running", List.of(), 3));
		enter(bobsRunning, ALICE, "open", "alice/pc");
		enter(bobsRunning, CAROL, "open", "carol/pc");
		enter(bobsRunning, DAVE, "open", "dave/pc");
		Effects started = tournaments.start(bobsRunning, BOB, T0);
		assertOk(started);
		// alice's unstarted tournament, and an invitation and an entry in carol's
		UUID alicesWaiting = create(ALICE, settings("Alice's waiting", List.of(), 2));
		UUID carolsWaiting = create(CAROL, settings("Carol's waiting", List.of(user("alice")), 1));
		UUID carolsOther = create(CAROL, settings("Carol's other", List.of(), 2));
		enter(carolsOther, ALICE, "open", "alice/pc");

		UserFootprint before = (UserFootprint) tournaments.userFootprint(ALICE.id(), "alice").reply();
		assertThat(before.entriesRunning()).isEqualTo(1);
		assertThat(before.entriesBeforeStart()).as("carol's invitation and entry").isEqualTo(2);
		assertThat(before.ownedUnstarted()).isEqualTo(1);
		assertThat(before.ownedRunning()).isEqualTo(1);
		assertThat((Boolean) tournaments.involved("alice").reply()).isTrue();

		Effects left = tournaments.leave(ALICE.id(), "alice", true, T0.plusSeconds(10));
		assertOk(left);
		assertThat(left.reply()).isEqualTo(before);

		assertRefused(tournaments.view(alicesWaiting), 404);
		assertThat(left.writes).contains(new Effects.DeleteTournament(alicesWaiting));
		TournamentView ownerless = view(tournaments.view(alicesRunning));
		assertThat(ownerless.owner()).isNull();
		assertThat(ownerless.status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(view(tournaments.view(bobsRunning)).entries())
			.filteredOn(entry -> entry.client().equals("alice/pc"))
			.singleElement()
			.satisfies(entry -> {
				assertThat(entry.status()).isEqualTo("withdrawn");
				assertThat(entry.withdrawnReason()).isEqualTo("account closed");
			});
		boolean alicePlayed = started.launches.stream()
			.anyMatch(launch -> launch.setup().white().client().equals("alice/pc")
					|| launch.setup().black().client().equals("alice/pc"));
		if (alicePlayed) {
			assertThat(left.aborts).as("her running game is lost by abandonment").isNotEmpty();
		}
		TournamentView invited = view(tournaments.view(carolsWaiting));
		assertThat(invited.settings().slots()).as("her empty user slot").isEmpty();
		assertThat(invited.settings().openSlots()).as("became an open slot").isEqualTo(2);
		assertThat(view(tournaments.view(carolsOther)).entries()).isEmpty();
		assertThat((Boolean) tournaments.involved("alice").reply()).isFalse();
	}

	@Test
	void blockingKeepsTheTournamentsButTakesThemOutOfTheQueueAndPausesTheSeries() {
		connect("alice/pc", "bob/pc", "carol/pc");
		UUID running = create(ALICE, settings("Running", List.of(), 2));
		enter(running, BOB, "open", "bob/pc");
		enter(running, CAROL, "open", "carol/pc");
		assertOk(tournaments.start(running, ALICE, T0));
		UUID queued = create(ALICE, settings("Queued", List.of(), 2));
		assertOk(tournaments.queue(queued, ALICE, T0));
		Effects series = tournaments.createSeries(new SeriesRequest("Daily", settings("ignored", 2), daily(), null, null,
				null), ADMIN, 0, T0, null);
		assertOk(series);
		UUID seriesId = ((SeriesView) series.reply()).id();
		// the admin's series is not alice's: it stays
		Effects own = tournaments.createSeries(new SeriesRequest("Alice's daily", settings("ignored", 2), daily(), null,
				null, null), ALICE, 1, T0, null);
		assertOk(own);
		UUID ownId = ((SeriesView) own.reply()).id();

		assertOk(tournaments.leave(ALICE.id(), "alice", false, T0.plusSeconds(10)));

		TournamentView stillRunning = view(tournaments.view(running));
		assertThat(stillRunning.owner()).isEqualTo("alice");
		TournamentView unqueued = view(tournaments.view(queued));
		assertThat(unqueued.owner()).isEqualTo("alice");
		assertThat(unqueued.queue().since()).as("out of the queue").isNull();
		assertThat(seriesView(ownId).state()).isEqualTo(Series.State.PAUSED);
		assertThat(seriesView(seriesId).state()).isEqualTo(Series.State.ACTIVE);
	}

	@Test
	void aBlockedOwnersTournamentWaitsAtItsStartTimeUntilTheOwnerIsUnblocked() {
		connect("alice/pc", "bob/pc");
		Instant at = T0.plusSeconds(3600);
		UUID dated = create(ALICE, settings("Dated", 2).withStartsAt(at));
		enter(dated, BOB, "open", "bob/pc");

		assertOk(tournaments.leave(ALICE.id(), "alice", false, T0.plusSeconds(10)));
		Effects blocked = tournaments.seriesWork(at);
		assertThat(((SeriesWork) blocked.reply()).starts()).isEmpty();
		assertThat(view(tournaments.view(dated)).start().waitingReason()).isEqualTo("the owner is blocked");

		assertOk(tournaments.unblocked(ALICE.id()));
		Effects open = tournaments.seriesWork(at.plusSeconds(60));
		assertThat(((SeriesWork) open.reply()).starts()).containsExactly(new SeriesWork.Start(dated, ALICE.id()));
	}

	@Test
	void closingEndsTheSeriesWithoutOwner() {
		connect("alice/pc", "bob/pc");
		Effects own = tournaments.createSeries(new SeriesRequest("Alice's daily", settings("ignored", 2), daily(), null,
				null, null), ALICE, 1, T0, null);
		assertOk(own);
		UUID ownId = ((SeriesView) own.reply()).id();

		Effects left = tournaments.leave(ALICE.id(), "alice", true, T0.plusSeconds(10));
		assertOk(left);

		SeriesView ended = seriesView(ownId);
		assertThat(ended.state()).isEqualTo(Series.State.ENDED);
		assertThat(ended.owner()).isNull();
	}

	@Test
	void aRenamedOwnerIsShownByTheNewName() {
		connect("alice/pc", "bob/pc");
		UUID waiting = create(ALICE, settings("Waiting", List.of(), 2));
		assertOk(tournaments.userRenamed(ALICE.id(), "alicia"));
		assertThat(view(tournaments.view(waiting)).owner()).isEqualTo("alicia");
	}

	private SeriesView seriesView(UUID id) {
		Effects effects = tournaments.seriesOne(id, ADMIN, true, T0.plusSeconds(20));
		assertOk(effects);
		return (SeriesView) effects.reply();
	}

	private static SeriesRule daily() {
		return new SeriesRule(List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun"), List.of("20:00"),
				"Europe/Zurich", "2026-12-16", null);
	}

	/** Clients with one engine and room for four games, so that they can be in several running tournaments. */
	private void connect(String... names) {
		for (String name : names) {
			clients.connect(name, Fakes.limits(4, 4), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		Effects created = tournaments.create(settings, owner, T0);
		assertOk(created);
		return view(created).id();
	}

	private void enter(UUID id, Account account, String slot, String client) {
		assertOk(tournaments.enter(id, account, slot, client, "engine", T0));
	}

	private static TournamentSettings settings(String name, List<Slot> slots, int openSlots) {
		return new TournamentSettings(name, null, null, null, null, null, null, slots, openSlots, null, null);
	}

	private static TournamentSettings settings(String name, int openSlots) {
		return settings(name, List.of(), openSlots);
	}

	private static Slot user(String name) {
		return new Slot(null, null, name);
	}

	private static TournamentView view(Effects effects) {
		assertOk(effects);
		return (TournamentView) effects.reply();
	}

	private static void assertOk(Effects effects) {
		assertThat(effects.failure()).as(effects.failure() == null ? "" : effects.failure().reason()).isNull();
	}

	private static void assertRefused(Effects effects, int status) {
		assertThat(effects.failure()).as("a failure").isNotNull();
		assertThat(effects.failure().status()).as(effects.failure().reason()).isEqualTo(status);
	}
}
