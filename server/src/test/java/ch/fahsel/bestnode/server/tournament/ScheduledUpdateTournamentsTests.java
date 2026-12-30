package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Held;
import ch.fahsel.bestnode.server.game.Holding;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.RunningGame;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Updates of server, clients and machine (F27, F28) hold the running games (F53), on the tournaments as a state
 * machine: the director calls {@link Tournaments#tick} as time passes.
 */
class ScheduledUpdateTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-20T01:00:00Z");

	/** T, an hour after the start. */
	private static final Instant T = T0.plus(Duration.ofHours(1));

	private static final Duration RETURN = UpdateProperties.DEFAULTS.returnLimit();

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	private Effects lastStart;

	@Test
	void onlyAdminsScheduleAnUpdateAtLeastAMinuteAheadWithVersionsThatLookLikeVersions() {
		assertThat(tournaments.scheduleUpdate(T, null, null, null, null, T0).failure().status()).isEqualTo(401);
		assertThat(tournaments.scheduleUpdate(T, null, null, null, BOB, T0).failure().status()).isEqualTo(403);
		assertThat(tournaments.scheduleUpdate(T0.plusSeconds(30), null, null, null, YOLO, T0).failure().field())
			.isEqualTo("at");
		assertThat(tournaments.scheduleUpdate(T, "next", null, null, YOLO, T0).failure().field())
			.isEqualTo("serverVersion");
		assertThat(tournaments.scheduleUpdate(T, null, "0.10", null, YOLO, T0).failure().field())
			.isEqualTo("clientVersion");
		assertThat(tournaments.cancelUpdate(YOLO, T0).failure().status()).isEqualTo(409);

		Effects scheduled = tournaments.scheduleUpdate(T, "0.11.0", " 0.10.0 ", "0.14", YOLO, T0);

		assertThat(scheduled.failure()).isNull();
		assertThat(scheduled.updateTimerChanged).isTrue();
		assertThat(scheduled.updateAt).isEqualTo(T);
		SiteUpdate saved = savedUpdate(scheduled);
		assertThat(saved.state()).isEqualTo(SiteUpdate.State.SCHEDULED);
		assertThat(saved.clientVersion()).isEqualTo("0.10.0");
		assertThat(saved.minimumProtocol()).isEqualTo("0.14");
		assertThat(saved.by()).isEqualTo("yolo");
		UpdateView.Update update = ((UpdateView) scheduled.reply()).update();
		assertThat(update.at()).isEqualTo(T);
		assertThat(update.reconnectAt()).isEqualTo(T.plusSeconds(30));
	}

	@Test
	void newGamesStartUntilTAndThenTheRunningOnesAreHeldAndTheServerUpdatesOnceAllAreWritten() {
		UUID id = started("cup");
		GameSetup first = lastStart.launches.getFirst().setup();
		tournaments.scheduleUpdate(T, "0.11.0", "0.10.0", null, YOLO, T0);
		assertThat(tournaments.tick(T.minusSeconds(1)).freezes).isEmpty();
		// a game started a second before T is held like any other: no cutoff, no replacement game
		GameSetup game = tournaments.gameEnded(played(first), T.minusSeconds(1)).launches.getFirst().setup();

		Effects due = tournaments.tick(T);

		assertThat(due.freezes).containsExactly(new Effects.Freeze(game.id(), Holding.FROZEN));
		assertThat(due.updateNow).isFalse();
		assertThat(savedHold(due)).isEqualTo(new UpdateHold(UpdateHold.Kind.UPDATE, T, null, Set.of("a", "b"),
				null));
		assertThat(view(tournaments.view(id)).pause().scope()).isEqualTo("update");
		assertThat(site(T).hold()).isEqualTo(new UpdateView.Hold(T, false, 0));

		tournaments.held(game.id(), Held.UNWRITTEN);
		assertThat(tournaments.tick(T.plusSeconds(5)).updateNow).as("a game that is not stored does not count").isFalse();
		tournaments.held(game.id(), Held.WRITTEN);
		Effects now = tournaments.tick(T.plusSeconds(10));

		assertThat(now.updateNow).isTrue();
		assertThat(now.updateVersion).isEqualTo("0.11.0");
		assertThat(now.aborts).isEmpty();
		assertThat(savedUpdate(now).state()).isEqualTo(SiteUpdate.State.UPDATING);
		// who holds a game is not told a version to update to, which would unload its engine
		var update = new Maintenance(Maintenance.Phase.UPDATE, T.plusSeconds(10), null, T.plusSeconds(40));
		assertThat(now.notices).contains(new Effects.Notice("a", update), new Effects.Notice("b", update));
		assertThat(site(T.plusSeconds(10)).hold().reached()).isTrue();
		assertThat(tournaments.tick(T.plusSeconds(15)).updateNow).as("once").isFalse();
		assertThat(tournaments.scheduleUpdate(T.plusSeconds(600), null, null, null, YOLO, T).failure().status())
			.isEqualTo(409);
	}

	@Test
	void noGameStartsWhileTheGamesAreHeld() {
		started("one");
		GameSetup first = lastStart.launches.getFirst().setup();
		GameSetup other = second("c", "d");
		tournaments.scheduleUpdate(T, null, null, null, YOLO, T0);
		tournaments.tick(T);

		// the move under way ended this game
		assertThat(tournaments.gameEnded(played(first), T.plusSeconds(1)).launches).isEmpty();
		tournaments.held(other.id(), Held.WRITTEN);

		assertThat(tournaments.tick(T.plusSeconds(5)).updateNow).isTrue();
	}

	@Test
	void aCancelledUpdateLetsItsHeldGamesGoOn() {
		started("cup");
		UUID game = lastStart.launches.getFirst().setup().id();
		tournaments.scheduleUpdate(T, null, null, null, YOLO, T0);
		tournaments.tick(T);
		tournaments.held(game, Held.WRITTEN);

		Effects cancelled = tournaments.cancelUpdate(YOLO, T.plusSeconds(2));

		assertThat(cancelled.freezes).containsExactly(new Effects.Freeze(game, Holding.FREE));
		assertThat(cancelled.notices).contains(
				new Effects.Notice(null, new Maintenance(Maintenance.Phase.CANCELLED, T, null, null)));
		assertThat(cancelled.updateTimerChanged).isTrue();
		assertThat(cancelled.updateAt).isNull();
		assertThat(site(T.plusSeconds(3))).isEqualTo(new UpdateView(null, null));
		assertThat(tournaments.tick(T.plusSeconds(5)).updateNow).isFalse();
	}

	@Test
	void anUpdateWaitsAnHourForALongMoveAndIsTriedAgainSixHoursLater() {
		started("slow");
		UUID game = lastStart.launches.getFirst().setup().id();
		tournaments.scheduleUpdate(T, "0.11.0", null, null, YOLO, T0);
		tournaments.tick(T);
		assertThat(tournaments.tick(T.plus(Duration.ofMinutes(59))).freezes).isEmpty();

		Instant late = T.plus(Duration.ofMinutes(60));
		Effects given = tournaments.tick(late);

		assertThat(given.updateNow).isFalse();
		assertThat(given.freezes).containsExactly(new Effects.Freeze(game, Holding.FREE));
		assertThat(savedUpdate(given).at()).isEqualTo(late.plus(Duration.ofHours(6)));
		assertThat(tournaments.tick(late.plus(Duration.ofHours(5))).freezes).isEmpty();
		assertThat(tournaments.tick(late.plus(Duration.ofHours(6))).freezes)
			.containsExactly(new Effects.Freeze(game, Holding.FROZEN));
	}

	@Test
	void everyClientHearsOnceOfAScheduledUpdate() {
		started("told");
		Maintenance scheduled = new Maintenance(Maintenance.Phase.SCHEDULED, T, "0.10.0", T.plusSeconds(30));
		tournaments.scheduleUpdate(T, null, "0.10.0", null, YOLO, T0);

		assertThat(tournaments.tick(T0).notices).containsExactly(new Effects.Notice("a", scheduled),
				new Effects.Notice("b", scheduled));
		assertThat(tournaments.tick(T0.plusSeconds(5)).notices).isEmpty();

		// a client that connects again hears it again
		tournaments.lobby(clients.disconnect("a").lobby(), T0);
		tournaments.tick(T0.plusSeconds(10));
		tournaments.lobby(clients.connect("a").lobby(), T0);
		assertThat(tournaments.tick(T0.plusSeconds(15)).notices).containsExactly(new Effects.Notice("a", scheduled));
	}

	@Test
	void clientsTooOldForTheNewVersionFinishTheirGamesWhileTheOthersPlayOn() {
		clients.speaks("a", "0.15");
		UUID old = started("old");
		GameSetup oldGame = lastStart.launches.getFirst().setup();
		GameSetup current = second("c", "d");
		tournaments.earlyAccess("2.0.0", "1.9.0", "0.19", T0);
		clients.speaks("b", "0.19").speaks("c", "0.19").speaks("d", "1.0");
		tournaments.lobby(clients.lobby(), T0);

		Effects waiting = tournaments.tick(T0);

		assertThat(waiting.freezes).as("nobody's game is interrupted").isEmpty();
		assertThat(site(T0).update().waitingGames()).isEqualTo(1);
		assertThat(site(T0).hold()).isNull();
		// the others go on, also with new games
		GameSetup next = tournaments.gameEnded(played(current), T0.plusSeconds(60)).launches.getFirst().setup();

		// the old client's game ends: no new one, not even against a current client, and it hears that it is free
		Effects ended = tournaments.gameEnded(played(oldGame), T0.plusSeconds(90));
		assertThat(ended.launches).isEmpty();
		Effects free = tournaments.tick(T0.plusSeconds(90));
		assertThat(free.notices).contains(new Effects.Notice("a",
				new Maintenance(Maintenance.Phase.FREE, T0, "1.9.0", T0.plusSeconds(30))));
		assertThat(free.freezes).as("now the pause begins").containsExactly(new Effects.Freeze(next.id(), Holding.FROZEN));

		// the update is put off; the old client came back with a new version and gets games again
		tournaments.lobby(clients.disconnect("a").lobby(), T0.plusSeconds(100));
		Instant late = T0.plusSeconds(90).plus(Duration.ofHours(1));
		tournaments.tick(late);
		Effects back = tournaments.lobby(clients.speaks("a", "0.19").connect("a").lobby(), late);
		assertThat(back.launches).hasSize(1);
		assertThat(view(tournaments.view(old)).games()).anyMatch(pairing -> pairing.status() == Pairing.Status.PLAYING);
	}

	@Test
	void anOldClientThatLeavesDuringItsGameStillFinishesIt() {
		clients.speaks("a", "0.15").speaks("b", "0.19");
		started("away");
		tournaments.earlyAccess("2.0.0", null, "0.19", T0);
		tournaments.tick(T0);

		tournaments.lobby(clients.disconnect("a").lobby(), T0.plusSeconds(5));

		assertThat(tournaments.tick(T0.plusSeconds(5)).freezes).isEmpty();
	}

	@Test
	void afterTheUpdateTheGamesGoOnOnlyOnceTheNewVersionHasProvenItself() {
		Restarted restarted = restarted();

		assertThat(restarted.server.tick(T.plusSeconds(60)).freezes).as("still held").isEmpty();
		Effects proven = restarted.server.proven(T.plusSeconds(65));

		assertThat(proven.freezes).containsExactly(new Effects.Freeze(restarted.game, Holding.FREE));
		assertThat(savedHold(proven).liftedAt()).isEqualTo(T.plusSeconds(65));
		assertThat(((UpdateView) restarted.server.siteUpdate(T.plusSeconds(70)).reply()).update().state())
			.isEqualTo(SiteUpdate.State.DONE);
	}

	@Test
	void aClientThatIsNotBackWithinTheLimitMakesItsHeldGameADraw() {
		Restarted restarted = restarted();
		Instant lifted = T.plusSeconds(65);
		restarted.server.proven(lifted);
		restarted.server.lobby(clients.connect("a").lobby(), lifted.plusSeconds(20));
		assertThat(restarted.server.tick(lifted.plus(RETURN).minusSeconds(1)).freezes).isEmpty();

		Effects over = restarted.server.tick(lifted.plus(RETURN));

		assertThat(over.freezes).containsExactly(new Effects.Freeze(restarted.game, Holding.NOT_CONTINUED));
		assertThat(over.writes).as("its end is still to come").doesNotContain(new Effects.SaveHold(null));
		restarted.server.held(restarted.game, Held.NO);
		assertThat(restarted.server.tick(lifted.plus(RETURN).plusSeconds(1)).writes).as("the update is over")
			.contains(new Effects.SaveHold(null));
	}

	@Test
	void aHeldGameWhoseClientsAreBackWithinTheLimitIsLeftAlone() {
		Restarted other = restarted();
		Instant lifted = T.plusSeconds(65);
		other.server.proven(lifted);
		other.server.lobby(clients.connect("a", "b").lobby(), lifted.plus(Duration.ofMinutes(9)));
		Effects both = other.server.tick(lifted.plus(RETURN));
		assertThat(both.freezes).isEmpty();
	}

	@Test
	void nobodyIsWaitedForAnyMoreOnceEveryClientIsBackAndItsGameGoesOn() {
		Restarted restarted = restarted();
		Instant lifted = T.plusSeconds(65);
		restarted.server.proven(lifted);
		restarted.server.lobby(clients.connect("a", "b").lobby(), lifted.plusSeconds(20));
		assertThat(restarted.server.tick(lifted.plusSeconds(21)).writes).as("its game is still held")
			.doesNotContain(new Effects.SaveHold(null));

		restarted.server.held(restarted.game, Held.NO);

		Effects over = restarted.server.tick(lifted.plusSeconds(25));
		assertThat(over.writes).as("the next update need not wait").contains(new Effects.SaveHold(null));
		assertThat(over.freezes).isEmpty();
	}

	@Test
	void aGameWithAClientThatWasAwayBeforeTheUpdateGoesOnWithItsClockRunning() {
		UUID id = started("away before");
		GameSetup game = lastStart.launches.getFirst().setup();
		tournaments.lobby(clients.disconnect("b").lobby(), T0);
		tournaments.scheduleUpdate(T, null, null, null, YOLO, T0);
		Effects due = tournaments.tick(T);
		assertThat(savedHold(due).clients()).containsExactly("a");
		tournaments.held(game.id(), Held.WRITTEN);
		tournaments.cancelUpdate(YOLO, T.plusSeconds(1));

		Effects over = tournaments.tick(T.plusSeconds(1).plus(RETURN));

		assertThat(over.freezes).containsExactly(new Effects.Freeze(game.id(), Holding.FREE_WITHOUT_AWAY));
		assertThat(view(tournaments.view(id)).games()).anyMatch(pairing -> pairing.status() == Pairing.Status.PLAYING);
	}

	@Test
	void theNextGameWaitsForAClientTheUpdateCutOffAndThenStartsWithoutIt() {
		started("next");
		GameSetup first = lastStart.launches.getFirst().setup();
		tournaments.maintenance(T, T0);
		// the move under way ended the game; b does not come back after the pause
		tournaments.gameEnded(played(first), T0.plusSeconds(1));
		tournaments.lobby(clients.disconnect("b").lobby(), T0.plusSeconds(2));

		assertThat(tournaments.maintenanceOver(T0.plusSeconds(3)).launches).as("b may be on its way").isEmpty();
		assertThat(tournaments.tick(T0.plusSeconds(3).plus(RETURN).minusSeconds(1)).launches).isEmpty();
		assertThat(tournaments.tick(T0.plusSeconds(3).plus(RETURN)).launches).as("its clock runs (F12)").hasSize(1);
	}

	@Test
	void anAdminsPauseOutlastsTheUpdatesAndTheOtherWayRound() {
		UUID id = started("both");
		UUID game = lastStart.launches.getFirst().setup().id();
		tournaments.maintenance(T, T0);
		tournaments.held(game, Held.WRITTEN);

		// an admin's pause set during the update's outlasts it
		assertThat(tournaments.pause(id, PauseMode.FREEZE, YOLO, T0.plusSeconds(1)).freezes).isEmpty();
		assertThat(tournaments.maintenanceOver(T0.plusSeconds(2)).freezes).isEmpty();
		assertThat(view(tournaments.view(id)).pause().scope()).isEqualTo("tournament");
		tournaments.lobby(clients.disconnect("b").lobby(), T0.plusSeconds(3));
		assertThat(tournaments.tick(T0.plusSeconds(2).plus(RETURN)).freezes).as("the admin's pause waits longer").isEmpty();

		// and the update's outlasts the admin's
		tournaments.maintenance(T, T0.plusSeconds(700));
		assertThat(tournaments.resume(id, YOLO, T0.plusSeconds(701)).freezes).isEmpty();
		assertThat(view(tournaments.view(id)).pause().scope()).isEqualTo("update");
		assertThat(tournaments.maintenanceOver(T0.plusSeconds(702)).freezes)
			.containsExactly(new Effects.Freeze(game, Holding.FREE));
	}

	@Test
	void theMachinesUpdaterHoldsTheGamesUntilItLiftsThePauseOrItsTimeIsOver() {
		started("machine");
		UUID game = lastStart.launches.getFirst().setup().id();
		assertThat(tournaments.maintenance(null, T0).failure().field()).isEqualTo("until");
		assertThat(tournaments.maintenance(T0, T0).failure().field()).isEqualTo("until");
		assertThat(tournaments.maintenance(T0.plus(Duration.ofMinutes(121)), T0).failure().field()).isEqualTo("until");

		Effects held = tournaments.maintenance(T, T0);
		assertThat(held.freezes).containsExactly(new Effects.Freeze(game, Holding.FROZEN));
		assertThat(held.reply()).isEqualTo(new MaintenanceView(false, 1, 0, T));
		tournaments.held(game, Held.WRITTEN);
		assertThat(tournaments.maintenance().reply()).isEqualTo(new MaintenanceView(true, 0, 1, T));
		// asking again moves its end, and the games stay held
		Instant later = T.plus(Duration.ofMinutes(30));
		Effects moved = tournaments.maintenance(later, T0.plusSeconds(10));
		assertThat(moved.freezes).isEmpty();
		assertThat(savedHold(moved).until()).isEqualTo(later);
		assertThat(tournaments.proven(T0.plusSeconds(20)).freezes).as("a restart does not lift it").isEmpty();

		// the server's own update waits meanwhile
		assertThat(tournaments.earlyAccess("0.11.0", null, null, T0.plusSeconds(20)).freezes).isEmpty();
		assertThat(tournaments.tick(T0.plusSeconds(25)).updateNow).isFalse();

		Effects over = tournaments.tick(later);
		assertThat(over.freezes).contains(new Effects.Freeze(game, Holding.FREE));
		assertThat(tournaments.maintenance().reply()).isEqualTo(new MaintenanceView(false, 0, 1, null));
		// once the game went on and the clients had their time, the waiting update holds the games itself
		tournaments.held(game, Held.NO);
		Instant after = later.plus(RETURN);
		assertThat(tournaments.tick(after).freezes).containsExactly(new Effects.Freeze(game, Holding.FROZEN));
		assertThat(tournaments.maintenance(after.plusSeconds(600), after).failure().status()).isEqualTo(409);
		assertThat(tournaments.maintenanceOver(after).freezes).as("only the updater's own pause").isEmpty();
	}

	@Test
	void theStartAfterTheUpdateEndsItAndAScheduledOneKeepsItsTimer() {
		var update = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.UPDATING, T, null, null, "peter", T0, null, null);
		var restart = new Effects();

		tournaments.restoreUpdate(update, T.plusSeconds(70), restart, null, version -> true);

		assertThat(savedUpdate(restart).state()).isEqualTo(SiteUpdate.State.DONE);
		assertThat(savedUpdate(restart).finishedAt()).isEqualTo(T.plusSeconds(70));
		assertThat(site(T.plusSeconds(80)).update().outcome()).isEqualTo("done");
		assertThat(site(T.plus(Duration.ofHours(2))).update()).isNull();

		var other = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var timer = new Effects();
		other.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, null, null, "peter", T0,
				null, null), T0, timer, null, version -> true);
		assertThat(timer.updateTimerChanged).isTrue();
		assertThat(timer.updateAt).isEqualTo(T);

		var late = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var afterT = new Effects();
		late.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, null, null, "peter", T0,
				null, null), T.plusSeconds(30), afterT, null, version -> true);
		assertThat(afterT.updateTimerChanged).as("a start after T does not stop the server again").isFalse();
		assertThat(savedUpdate(afterT).state()).isEqualTo(SiteUpdate.State.DONE);
	}

	@Test
	void earlyAccessHoldsTheGamesAtOnceAndUpdates() {
		started("early");
		GameSetup game = lastStart.launches.getFirst().setup();
		Instant found = T0.plusSeconds(60);

		Effects pending = tournaments.earlyAccess("0.11.0", "0.10.0", "0.14", found);

		assertThat(savedUpdate(pending).earlyAccess()).isTrue();
		assertThat(savedUpdate(pending).at()).isEqualTo(found);
		assertThat(tournaments.earlyAccess("0.11.0", "0.10.0", "0.14", found.plusSeconds(60)).writes)
			.as("the same release again changes nothing")
			.isEmpty();
		assertThat(tournaments.tick(found.plusSeconds(5)).freezes)
			.containsExactly(new Effects.Freeze(game.id(), Holding.FROZEN));
		tournaments.held(game.id(), Held.WRITTEN);
		assertThat(tournaments.tick(found.plusSeconds(9)).updateVersion).isEqualTo("0.11.0");
	}

	@Test
	void anUpdateAnAdminScheduledGoesBeforeEarlyAccessAndANewerReleaseReplacesThePendingOne() {
		tournaments.scheduleUpdate(T, "0.11.0", null, null, YOLO, T0);
		assertThat(tournaments.earlyAccess("0.12.0", null, null, T0).writes).isEmpty();
		assertThat(site(T0).update().earlyAccess()).isFalse();
		tournaments.cancelUpdate(YOLO, T0);

		tournaments.earlyAccess("0.12.0", null, null, T0);
		Effects newer = tournaments.earlyAccess("0.12.1", null, null, T0.plusSeconds(30));
		assertThat(savedUpdate(newer).serverVersion()).isEqualTo("0.12.1");

		// with no game running it updates at the next tick
		assertThat(tournaments.tick(T0.plusSeconds(31)).updateVersion).isEqualTo("0.12.1");
		assertThat(tournaments.earlyAccess("0.12.2", null, null, T0.plusSeconds(40)).writes).as("under way").isEmpty();
	}

	@Test
	void anUndoneVersionFailsTheUpdateAndAPendingEarlyAccessUpdateGoesOnAfterAStart() {
		var update = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.UPDATING, T, "0.11.0", null, "early access",
				T0, null, null, true, null);
		var restart = new Effects();

		tournaments.restoreUpdate(update, T.plusSeconds(200), restart, "it did not start within 180 s", version -> true);

		assertThat(savedUpdate(restart).state()).isEqualTo(SiteUpdate.State.FAILED);
		assertThat(savedUpdate(restart).outcome()).contains("180 s");

		var other = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var pending = new Effects();
		other.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T0, "0.12.0", null,
				"early access", T0, null, null, true, null), T, pending, null, version -> true);
		assertThat(pending.writes).as("not done although it was due").isEmpty();
		assertThat(other.tick(T).updateVersion).as("this version has yet to prove itself").isNull();
		other.proven(T);
		assertThat(other.tick(T).updateVersion).isEqualTo("0.12.0");
	}

	@Test
	void aClientThatConnectsDuringThePauseIsWaitedForLikeTheOthers() {
		tournaments.lobby(clients.connect("a").lobby(), T0);
		Effects begins = tournaments.maintenance(T, T0);
		assertThat(savedHold(begins).clients()).containsExactly("a");

		Effects joins = tournaments.lobby(clients.connect("b").lobby(), T0.plusSeconds(10));

		assertThat(savedHold(joins).clients()).containsExactlyInAnyOrder("a", "b");
		tournaments.lobby(clients.disconnect("a").disconnect("b").lobby(), T0.plusSeconds(20));
		tournaments.maintenanceOver(T0.plusSeconds(30));
		tournaments.lobby(clients.connect("a").lobby(), T0.plusSeconds(40));
		assertThat(tournaments.tick(T0.plusSeconds(41)).writes).doesNotContain(new Effects.SaveHold(null));
	}

	/** After a crash the lobby is empty: an update that is due waits for the clients the crash cut off. */
	@Test
	void anUpdateDueRightAfterACrashWaitsUntilTheClientsAreBack() {
		Tournaments server = restarted(false, new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, "0.12.0", null,
				"early access", T0, null, null, true, "0.19")).server;
		Instant start = T.plusSeconds(50);
		clients.speaks("a", "0.15").speaks("b", "0.19");
		assertThat(server.tick(start).writes).isEmpty();
		server.proven(start.plusSeconds(1));
		Effects oneBack = server.lobby(clients.connect("b").lobby(), start.plusSeconds(2));
		server.advance(oneBack, start.plusSeconds(2));
		assertThat(oneBack.updateNow).isFalse();
		assertThat(oneBack.writes).noneMatch(Effects.SaveHold.class::isInstance);

		// maintenance in that time waits afterwards for the one still away, too
		assertThat(savedHold(server.maintenance(start.plusSeconds(600), start.plusSeconds(3))).clients())
			.containsExactlyInAnyOrder("a", "b");
	}

	@Test
	void aClientTooOldThatIsAwayWhenTheUpdateFallsDueIsStillWaitedFor() {
		clients.speaks("a", "0.15").speaks("b", "0.19");
		started("old");
		tournaments.lobby(clients.disconnect("a").lobby(), T0.plusSeconds(1));

		tournaments.earlyAccess("2.0.0", "1.9.0", "0.19", T0.plusSeconds(2));
		assertThat(tournaments.tick(T0.plusSeconds(2)).freezes).as("known although it is away").isEmpty();
	}

	/** Nobody knew its protocol when the pause began: it was away since the start. */
	@Test
	void aClientTooOldThatIsBackDuringThePauseFinishesItsGameFirst() {
		clients.speaks("a", "0.15").speaks("b", "0.19");
		Restarted restarted = restarted(false, new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, "0.12.0",
				null, "early access", T0, null, null, true, "0.19"));
		Tournaments server = restarted.server;
		Instant start = T.plusSeconds(50);
		server.proven(start);
		server.restartGraceOver(start.plusSeconds(900));
		assertThat(savedHold(server.tick(start.plusSeconds(900))).active()).isTrue();
		Effects back = server.lobby(clients.connect("a", "b").lobby(), start.plusSeconds(901));
		server.advance(back, start.plusSeconds(901));
		server.held(restarted.game, Held.WRITTEN);
		Effects next = server.tick(start.plusSeconds(902));
		assertThat(back.updateNow || next.updateNow).isFalse();
		assertThat(savedHold(back).active()).isFalse();
	}

	@Test
	void aProofAfterTheServerBeganToStopLeavesTheGamesHeldForTheNextVersion() {
		started("stopping");
		GameSetup game = lastStart.launches.getFirst().setup();
		tournaments.scheduleUpdate(T, "0.11.0", null, null, YOLO, T0);
		tournaments.tick(T);
		tournaments.held(game.id(), Held.WRITTEN);
		assertThat(tournaments.tick(T.plusSeconds(1)).updateNow).isTrue();

		Effects late = tournaments.proven(T.plusSeconds(2));

		assertThat(late.writes).isEmpty();
		assertThat(late.freezes).isEmpty();
	}

	@Test
	void aHeldGameWhoseClientLeavesAgainBeforeItGoesOnIsDrawnToo() {
		Restarted restarted = restarted();
		Instant lifted = T.plusSeconds(65);
		restarted.server.proven(lifted);
		restarted.server.lobby(clients.connect("a", "b").lobby(), lifted.plus(RETURN).minusSeconds(1));
		assertThat(restarted.server.tick(lifted.plus(RETURN)).freezes).isEmpty();
		restarted.server.lobby(clients.disconnect("b").lobby(), lifted.plus(RETURN).plusSeconds(1));

		assertThat(restarted.server.tick(lifted.plus(RETURN).plus(RETURN)).freezes)
			.containsExactly(new Effects.Freeze(restarted.game, Holding.NOT_CONTINUED));
	}

	@Test
	void aHeldGameWhoseEngineIsNeverReadyIsDrawnInTheEnd() {
		Restarted restarted = restarted();
		Instant lifted = T.plusSeconds(65);
		restarted.server.proven(lifted);
		restarted.server.lobby(clients.connect("a", "b").lobby(), lifted.plusSeconds(20));
		assertThat(restarted.server.tick(lifted.plus(RETURN)).freezes).isEmpty();

		assertThat(restarted.server.tick(lifted.plus(RETURN).plus(RETURN)).freezes)
			.containsExactly(new Effects.Freeze(restarted.game, Holding.NOT_CONTINUED));
	}

	/** A game that goes on in this moment still counts as held: the next update must not stop the server on it. */
	@Test
	void theNextUpdateWaitsUntilTheGamesOfTheLastOneHaveGoneOnOrEnded() {
		Restarted restarted = restarted();
		Instant lifted = T.plusSeconds(65);
		restarted.server.proven(lifted);
		restarted.server.earlyAccess("0.12.0", null, null, lifted.plusSeconds(1));
		restarted.server.lobby(clients.connect("a").lobby(), lifted.plusSeconds(20));

		Effects over = restarted.server.tick(lifted.plus(RETURN));

		assertThat(over.updateNow).isFalse();
		assertThat(over.freezes).containsExactly(new Effects.Freeze(restarted.game, Holding.NOT_CONTINUED));
		assertThat(restarted.server.tick(lifted.plus(RETURN).plusSeconds(1)).updateNow).isFalse();
	}

	@Test
	void aScheduledUpdateThatACrashCameBeforeIsStillInstalled() {
		var stored = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, "0.12.0", null, "peter", T0, null,
				null);
		var same = new Effects();
		tournaments.restoreUpdate(stored, T.plusSeconds(60), same, null, version -> true);
		assertThat(savedUpdate(same).state()).isEqualTo(SiteUpdate.State.DONE);

		var other = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var old = new Effects();
		other.restoreUpdate(stored, T.plusSeconds(60), old, null, version -> false);
		assertThat(old.writes).isEmpty();
		other.proven(T.plusSeconds(61));
		assertThat(other.tick(T.plusSeconds(61)).updateVersion).isEqualTo("0.12.0");
	}

	@Test
	void anUpdateWaitsOnlyShortlyForALostWrite() {
		started("lost write");
		GameSetup game = lastStart.launches.getFirst().setup();
		tournaments.scheduleUpdate(T, null, null, null, YOLO, T0);
		tournaments.tick(T);
		tournaments.held(game.id(), Held.UNWRITTEN);
		assertThat(tournaments.tick(T.plusSeconds(119)).freezes).isEmpty();

		assertThat(tournaments.tick(T.plusSeconds(120)).freezes)
			.containsExactly(new Effects.Freeze(game.id(), Holding.FREE));
	}

	@Test
	void aSecondStopWhileTheClientsComeBackGivesThemTheirTimeAgain() {
		var lifted = new UpdateHold(UpdateHold.Kind.UPDATE, T, null, Set.of("a", "b"), T.plusSeconds(60));
		var restart = new Effects();
		Instant start = T.plusSeconds(600);

		new Tournaments(List.of(), List.of(), new Pauses(null, Map.of(), lifted), PROPERTIES, UUID::randomUUID, restart,
				start);

		assertThat(savedHold(restart).liftedAt()).isEqualTo(start);
	}

	/** The server that started again after an update, with the game the last one held. */
	private record Restarted(Tournaments server, UUID game) {
	}

	private Restarted restarted() {
		return restarted(true, null);
	}

	/** Starts a server with a running game; with a hold it is held, without one the last run crashed. */
	private Restarted restarted(boolean held, SiteUpdate scheduled) {
		UUID id = started("restart " + ids.get());
		GameSetup game = lastStart.launches.getFirst().setup();
		UpdateHold hold = null;
		SiteUpdate update = scheduled;
		if (held) {
			tournaments.scheduleUpdate(T, "0.11.0", null, null, YOLO, T0);
			hold = savedHold(tournaments.tick(T));
			tournaments.held(game.id(), Held.WRITTEN);
			update = savedUpdate(tournaments.tick(T.plusSeconds(5)));
		}
		var stored = new Tournament(id, BergerTests.settings(Format.ROUND_ROBIN, List.of()), TournamentStatus.RUNNING, T0, T0,
				null, List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						game.id())));
		var running = new RunningGame(game, T0, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", 290_000,
				300_000, List.of(new PlayedMove("e2e4", "e4", 290_000, 10_000, 0, null, 0, 0)),
				held ? T.plusSeconds(3) : null, List.of());
		var restart = new Effects();
		clients.disconnect("a").disconnect("b");
		var server = new Tournaments(List.of(stored), List.of(running), new Pauses(null, Map.of(), hold), PROPERTIES,
				UUID::randomUUID, restart, T.plusSeconds(50));
		server.restoreUpdate(update, T.plusSeconds(50), restart, null, version -> true);
		if (held) {
			assertThat(restart.launches).singleElement().satisfies(launch -> {
				assertThat(launch.setup().id()).isEqualTo(game.id());
				assertThat(launch.frozen()).isTrue();
			});
		}
		return new Restarted(server, game.id());
	}


	private UUID started(String name) {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		UUID id = view(tournaments.create(new TournamentSettings(name, Format.DOUBLE_ROUND_ROBIN, 300_000L, 3_000L, null,
				null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		for (String entrant : List.of("a", "b")) {
			assertThat(tournaments.enter(id, YOLO, null, entrant, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, YOLO, T0);
		assertThat(lastStart.failure()).isNull();
		assertThat(lastStart.launches).hasSize(1);
		return id;
	}

	/** Two more entrants in a tournament of their own. */
	private GameSetup second(String white, String black) {
		tournaments.lobby(clients.connect(white, black).lobby(), T0);
		UUID id = view(tournaments.create(new TournamentSettings(white + black, Format.DOUBLE_ROUND_ROBIN, 300_000L, 3_000L,
				null, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		tournaments.enter(id, YOLO, null, white, "engine", T0);
		tournaments.enter(id, YOLO, null, black, "engine", T0);
		return tournaments.start(id, YOLO, T0).launches.getFirst().setup();
	}

	private UpdateHold savedHold(Effects effects) {
		return effects.writes.stream()
			.filter(Effects.SaveHold.class::isInstance)
			.map(write -> ((Effects.SaveHold) write).hold())
			.reduce((first, second) -> second)
			.orElseThrow();
	}

	private static SiteUpdate savedUpdate(Effects effects) {
		return effects.writes.stream()
			.filter(Effects.SaveUpdate.class::isInstance)
			.map(write -> ((Effects.SaveUpdate) write).update())
			.reduce((first, second) -> second)
			.orElseThrow();
	}

	private UpdateView site(Instant now) {
		return (UpdateView) tournaments.siteUpdate(now).reply();
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
