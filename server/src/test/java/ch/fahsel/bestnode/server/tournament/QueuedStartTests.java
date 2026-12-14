package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** A tournament queued behind its owner's running one starts by itself when that one ends; admins run several (F33). */
class QueuedStartTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Account ADMIN = new Account(UUID.randomUUID(), "root", "root@example.org", true);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void aQueuedTournamentStartsByItselfWhenTheRunningOneFinishes() {
		connect("bob/pc", "carol/pc");
		UUID first = filled(ALICE, "First");
		UUID second = filled(ALICE, "Second");
		UUID third = filled(ALICE, "Third");
		Effects running = tournaments.start(first, ALICE, T0);
		assertOk(running);
		assertThat(view(tournaments.view(second)).queue().running()).isEqualTo(new QueueView.Running(first, "First"));

		Effects refused = tournaments.start(second, ALICE, T0);
		assertRefused(refused, 409);
		assertThat(refused.failure().reason()).contains("one tournament at a time: queue this one");
		QueueView queued = view(tournaments.queue(second, ALICE, T0.plusSeconds(1))).queue();
		assertThat(queued.since()).isEqualTo(T0.plusSeconds(1));
		assertThat(queued.position()).isEqualTo(1);
		assertThat(view(tournaments.queue(third, ALICE, T0.plusSeconds(2))).queue().position()).isEqualTo(2);
		assertThat(summary(third).queuePosition()).isEqualTo(2);
		assertRefused(tournaments.queue(third, ALICE, T0), 409);

		Effects finished = tournaments.gameEnded(played(running), T0.plusSeconds(60));
		assertThat(view(tournaments.view(first)).status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(finished.queuedStarts).containsExactly(second);
		assertThat(finished.events).anyMatch(event -> event.tournamentId().equals(third)
				&& event.type().equals(TournamentEvent.STATUS));

		Effects started = tournaments.startQueued(second, T0.plusSeconds(61), null, List.of());
		assertOk(started);
		TournamentView now = view(tournaments.view(second));
		assertThat(now.status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(now.queue()).isNull();
		assertThat(started.launches).hasSize(1);
		QueueView next = view(tournaments.view(third)).queue();
		assertThat(next.position()).isEqualTo(1);
		assertThat(next.running()).isEqualTo(new QueueView.Running(second, "Second"));
		// asking again changes nothing: it is no longer queued
		Effects again = tournaments.startQueued(second, T0.plusSeconds(62), null, List.of());
		assertThat(again.writes).isEmpty();
		assertThat(again.queuedStarts).isEmpty();
	}

	@Test
	void cancellingTheRunningOneStartsTheFirstQueued() {
		connect("bob/pc", "carol/pc");
		UUID first = filled(ALICE, "First");
		UUID second = filled(ALICE, "Second");
		assertOk(tournaments.start(first, ALICE, T0));
		assertOk(tournaments.queue(second, ALICE, T0));

		Effects cancelled = tournaments.cancel(first, ALICE, T0.plusSeconds(10));

		assertThat(cancelled.queuedStarts).containsExactly(second);
		assertOk(tournaments.startQueued(second, T0.plusSeconds(11), null, List.of()));
		assertThat(view(tournaments.view(second)).status()).isEqualTo(TournamentStatus.RUNNING);
	}

	@Test
	void aQueuedTournamentStaysOpenAndLeavesTheQueueOnRequestOrDeletion() {
		connect("bob/pc", "carol/pc", "dave/pc");
		UUID first = filled(ALICE, "First");
		assertRefused(tournaments.queue(first, ALICE, T0), 409);
		UUID second = create(ALICE, "Second", 3);
		UUID third = create(ALICE, "Third", 2);
		UUID fourth = create(ALICE, "Fourth", 2);
		assertOk(tournaments.start(first, ALICE, T0));
		assertRefused(tournaments.queue(second, BOB, T0), 403);
		assertOk(tournaments.queue(second, ALICE, T0));
		assertOk(tournaments.queue(third, ALICE, T0.plusSeconds(1)));
		assertOk(tournaments.queue(fourth, ADMIN, T0.plusSeconds(2)));

		// entries are still open, and so are the settings
		enter(second, BOB, "bob/pc");
		enter(second, CAROL, "carol/pc");
		assertThat(view(tournaments.view(second)).entries()).hasSize(2);
		assertOk(tournaments.update(second, settings("Second Cup", 3), ALICE, T0));
		assertThat(view(tournaments.view(second)).queue().position()).isEqualTo(1);

		assertOk(tournaments.unqueue(second, ALICE));
		assertRefused(tournaments.unqueue(second, ALICE), 409);
		assertThat(view(tournaments.view(second)).queue().position()).isZero();
		assertThat(view(tournaments.view(third)).queue().position()).isEqualTo(1);
		assertOk(tournaments.delete(third, ALICE));
		assertThat(view(tournaments.view(fourth)).queue().position()).isEqualTo(1);
		assertRefused(tournaments.queue(first, ALICE, T0), 409);
	}

	@Test
	void aRefusedStartFromTheQueueLeavesItWithTheReasonAndTheNextOneIsTried() {
		connect("bob/pc", "carol/pc");
		UUID first = filled(ALICE, "First");
		UUID lonely = create(ALICE, "Lonely", 2);
		UUID next = filled(ALICE, "Next");
		enter(lonely, BOB, "bob/pc");
		assertOk(tournaments.start(first, ALICE, T0));
		assertOk(tournaments.queue(lonely, ALICE, T0));
		assertOk(tournaments.queue(next, ALICE, T0.plusSeconds(1)));
		tournaments.cancel(first, ALICE, T0.plusSeconds(5));

		Effects refused = tournaments.startQueued(lonely, T0.plusSeconds(6), null, List.of());

		assertThat(refused.failure()).isNull();
		assertThat(refused.queuedStarts).containsExactly(next);
		QueueView queue = view(tournaments.view(lonely)).queue();
		assertThat(queue.position()).isZero();
		assertThat(queue.refusal()).isEqualTo(new Tournament.QueueRefusal(T0.plusSeconds(6),
				"a tournament needs at least 2 entries to start"));
		assertThat(refused.writes).anyMatch(write -> write instanceof Effects.SaveTournament(Tournament saved)
				&& saved.id().equals(lonely) && !saved.queued() && saved.queueRefusal() != null);
		assertOk(tournaments.startQueued(next, T0.plusSeconds(7), null, List.of()));
		// queueing again clears the refusal
		assertOk(tournaments.queue(lonely, ALICE, T0.plusSeconds(8)));
		assertThat(view(tournaments.view(lonely)).queue().refusal()).isNull();
	}

	@Test
	void aQueuedStartWaitsWhenTheOwnerStartedAnotherMeanwhile() {
		connect("bob/pc", "carol/pc");
		UUID first = filled(ALICE, "First");
		UUID queued = filled(ALICE, "Queued");
		UUID other = filled(ALICE, "Other");
		assertOk(tournaments.start(first, ALICE, T0));
		assertOk(tournaments.queue(queued, ALICE, T0));
		tournaments.cancel(first, ALICE, T0.plusSeconds(1));
		assertOk(tournaments.start(other, ALICE, T0.plusSeconds(2)));

		Effects waits = tournaments.startQueued(queued, T0.plusSeconds(3), null, List.of());

		assertThat(waits.writes).isEmpty();
		assertThat(view(tournaments.view(queued)).queue().position()).isEqualTo(1);
		assertThat(tournaments.cancel(other, ALICE, T0.plusSeconds(4)).queuedStarts).containsExactly(queued);
	}

	@Test
	void theNextQueuedOneStartsWhenTheDueOneIsDeletedOrLeavesTheQueueMeanwhile() {
		connect("bob/pc", "carol/pc");
		UUID first = filled(ALICE, "First");
		UUID deleted = filled(ALICE, "Deleted");
		UUID left = filled(ALICE, "Left");
		UUID last = filled(ALICE, "Last");
		assertOk(tournaments.start(first, ALICE, T0));
		assertOk(tournaments.queue(deleted, ALICE, T0));
		assertOk(tournaments.queue(left, ALICE, T0.plusSeconds(1)));
		assertOk(tournaments.queue(last, ALICE, T0.plusSeconds(2)));
		assertThat(tournaments.cancel(first, ALICE, T0.plusSeconds(3)).queuedStarts).containsExactly(deleted);

		// while its book is read, the due one is deleted: the next one is asked for
		Effects afterDelete = tournaments.delete(deleted, ALICE);
		assertThat(afterDelete.queuedStarts).containsExactly(left);
		assertThat(tournaments.startQueued(deleted, T0.plusSeconds(4), null, List.of()).queuedStarts).isEmpty();
		// and the next one leaves the queue: the last one is asked for, also by the late start of the one that left
		assertThat(tournaments.unqueue(left, ALICE).queuedStarts).containsExactly(last);
		assertThat(tournaments.startQueued(left, T0.plusSeconds(5), null, List.of()).queuedStarts)
			.containsExactly(last);
		assertOk(tournaments.startQueued(last, T0.plusSeconds(6), null, List.of()));
		assertThat(view(tournaments.view(last)).status()).isEqualTo(TournamentStatus.RUNNING);
		assertThat(view(tournaments.view(left)).status()).isEqualTo(TournamentStatus.REGISTERING);
	}

	@Test
	void theRunningOneIsNamedOnlyToThoseWhoMaySeeIt() {
		connect("bob/pc", "carol/pc");
		UUID secret = view(tournaments.create(new TournamentSettings("Secret", null, null, null, null, null,
				Visibility.USERS, List.of(), 2, null, null), ALICE, T0)).id();
		UUID queued = filled(ALICE, "Public");
		enter(secret, BOB, "bob/pc");
		enter(secret, CAROL, "carol/pc");
		assertOk(tournaments.start(secret, ALICE, T0));

		assertThat(view(tournaments.view(queued)).queue().running()).isEqualTo(new QueueView.Running(secret, null));
		UUID members = view(tournaments.create(new TournamentSettings("Members", null, null, null, null, null,
				Visibility.USERS, List.of(), 2, null, null), ALICE, T0)).id();
		assertThat(view(tournaments.view(members)).queue().running()).isEqualTo(new QueueView.Running(secret, "Secret"));
	}

	@Test
	void adminsRunSeveralTournamentsAndStartOthersTournamentsBesideTheirRunningOne() {
		connect("bob/pc", "carol/pc");
		UUID one = filled(ADMIN, "One");
		UUID two = filled(ADMIN, "Two");
		UUID three = filled(ADMIN, "Three");
		assertOk(tournaments.start(one, ADMIN, T0));
		assertOk(tournaments.start(two, ADMIN, T0));
		assertOk(tournaments.start(three, ADMIN, T0));

		UUID first = filled(ALICE, "First");
		UUID second = filled(ALICE, "Second");
		assertOk(tournaments.start(first, ALICE, T0));
		assertRefused(tournaments.start(second, ALICE, T0), 409);
		assertOk(tournaments.start(second, ADMIN, T0));
		assertThat(view(tournaments.view(second)).status()).isEqualTo(TournamentStatus.RUNNING);
	}

	@Test
	void afterARestartAnOwnerWhoRunsNoneGetsTheirFirstQueuedOneStarted() {
		var settings = settings("Queued", 2).withDefaults(PROPERTIES);
		var queued = new Tournament(new UUID(1, 1), settings, TournamentStatus.REGISTERING, T0, null, null, List.of(),
				List.of(), ALICE.id(), "alice", List.of(), List.of(), T0, null);
		var later = new Tournament(new UUID(1, 2), settings("Later", 2).withDefaults(PROPERTIES),
				TournamentStatus.REGISTERING, T0, null, null, List.of(), List.of(), ALICE.id(), "alice", List.of(),
				List.of(), T0.plusSeconds(1), null);
		var restart = new Effects();

		new Tournaments(List.of(later, queued), PROPERTIES, UUID::randomUUID, restart);

		assertThat(restart.queuedStarts).containsExactly(queued.id());
	}

	private void connect(String... names) {
		for (String name : names) {
			clients.connect(name, Fakes.limits(8, 8), Fakes.engine(name + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	/** A tournament of the owner with bob's and carol's engines entered. */
	private UUID filled(Account owner, String name) {
		UUID id = create(owner, name, 2);
		enter(id, BOB, "bob/pc");
		enter(id, CAROL, "carol/pc");
		return id;
	}

	private UUID create(Account owner, String name, int openSlots) {
		return view(tournaments.create(settings(name, openSlots), owner, T0)).id();
	}

	private void enter(UUID id, Account account, String client) {
		assertOk(tournaments.enter(id, account, "open", client, "engine", T0));
	}

	@SuppressWarnings("unchecked")
	private TournamentSummary summary(UUID id) {
		return ((List<TournamentSummary>) tournaments.list(null, ALICE, true).reply()).stream()
			.filter(each -> each.id().equals(id))
			.findFirst()
			.orElseThrow();
	}

	private static FinishedGame played(Effects started) {
		return new FinishedGame(started.launches.getFirst().setup(), Result.WHITE_WINS, Termination.NORMAL, "test",
				List.of(), T0, T0, true);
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
