package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** An admin schedules an update of server and clients (F27), on the tournaments as a state machine. */
class ScheduledUpdateTournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-20T01:00:00Z");

	/** T, an hour after the start: a 5 min + 3 s tournament gets no new game from T - 16 min - 5 min on. */
	private static final Instant T = T0.plus(Duration.ofHours(1));

	private static final Instant CUTOFF = T.minus(Duration.ofMinutes(21));

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	private Effects lastStart;

	@Test
	void onlyAdminsScheduleAnUpdateAtLeastAMinuteAheadWithVersionsThatLookLikeVersions() {
		assertThat(tournaments.scheduleUpdate(T, null, null, null, T0).failure().status()).isEqualTo(401);
		assertThat(tournaments.scheduleUpdate(T, null, null, BOB, T0).failure().status()).isEqualTo(403);
		assertThat(tournaments.scheduleUpdate(T0.plusSeconds(30), null, null, YOLO, T0).failure().field())
			.isEqualTo("at");
		assertThat(tournaments.scheduleUpdate(T, "next", null, YOLO, T0).failure().field()).isEqualTo("serverVersion");
		assertThat(tournaments.scheduleUpdate(T, null, "0.10", YOLO, T0).failure().field()).isEqualTo("clientVersion");
		assertThat(tournaments.cancelUpdate(YOLO, T0).failure().status()).isEqualTo(409);
		assertThat(tournaments.updatePreview(T, BOB, T0).failure().status()).isEqualTo(403);

		Effects scheduled = tournaments.scheduleUpdate(T, "0.11.0", " 0.10.0 ", YOLO, T0);

		assertThat(scheduled.failure()).isNull();
		assertThat(scheduled.updateTimerChanged).isTrue();
		assertThat(scheduled.updateAt).isEqualTo(T);
		assertThat(scheduled.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class, write -> {
				assertThat(write.update().state()).isEqualTo(SiteUpdate.State.SCHEDULED);
				assertThat(write.update().clientVersion()).isEqualTo("0.10.0");
				assertThat(write.update().by()).isEqualTo("yolo");
			});
		UpdateView.Update update = ((UpdateView) scheduled.reply()).update();
		assertThat(update.at()).isEqualTo(T);
		assertThat(update.reconnectAt()).isEqualTo(T.plus(Duration.ofMinutes(2)));
		assertThat(update.marginMs()).isEqualTo(Duration.ofMinutes(5).toMillis());
	}

	@Test
	void aTournamentGetsNoNewGameFromItsCutoffOnAndAgainOnceTheUpdateIsCancelled() {
		UUID id = started("cup");
		GameSetup first = lastStart.launches.getFirst().setup();
		tournaments.scheduleUpdate(T, null, null, YOLO, T0);
		assertThat(view(tournaments.view(id)).cutoff()).isEqualTo(CUTOFF);
		assertThat(((List<?>) tournaments.updatePreview(T, YOLO, T0).reply())).singleElement()
			.isInstanceOfSatisfying(UpdateView.Cutoff.class, cutoff -> {
				assertThat(cutoff.cutoff()).isEqualTo(CUTOFF);
				assertThat(cutoff.passed()).isFalse();
				assertThat(cutoff.notStarted()).isEqualTo(1);
			});

		Effects ended = tournaments.gameEnded(played(first), CUTOFF);

		assertThat(ended.launches).isEmpty();
		Effects cancelled = tournaments.cancelUpdate(YOLO, CUTOFF.plusSeconds(60));
		assertThat(cancelled.launches).hasSize(1);
		assertThat(cancelled.notices).contains(
				new Effects.Notice(null, new Maintenance(Maintenance.Phase.CANCELLED, T, null, null)));
		assertThat(cancelled.updateTimerChanged).isTrue();
		assertThat(cancelled.updateAt).isNull();
		assertThat(view(tournaments.view(id)).cutoff()).isNull();
		assertThat(((UpdateView) tournaments.siteUpdate(CUTOFF).reply()).update()).isNull();
	}

	@Test
	void aGameAssignedBeforeTheCutoffStartsAndOneAfterItWaits() {
		UUID id = started("before");
		GameSetup first = lastStart.launches.getFirst().setup();
		tournaments.scheduleUpdate(T, null, null, YOLO, T0);

		assertThat(tournaments.gameEnded(played(first), CUTOFF.minusSeconds(1)).launches).hasSize(1);
		assertThat(view(tournaments.view(id)).games()).filteredOn(pairing -> pairing.status() == Pairing.Status.PLAYING)
			.hasSize(1);
	}

	@Test
	void everyClientHearsOfTheUpdateAndIsToldOnceItGetsNoMoreGame() {
		started("free");
		GameSetup first = lastStart.launches.getFirst().setup();
		tournaments.lobby(clients.connect("idle").lobby(), T0);
		Maintenance scheduled = new Maintenance(Maintenance.Phase.SCHEDULED, T, "0.10.0", T.plus(Duration.ofMinutes(2)));
		Maintenance free = new Maintenance(Maintenance.Phase.FREE, T, "0.10.0", T.plus(Duration.ofMinutes(2)));

		Effects told = tournaments.scheduleUpdate(T, null, "0.10.0", YOLO, T0);

		// a client without entries is free at once; the players hear that an update is scheduled
		assertThat(told.notices).containsExactlyInAnyOrder(new Effects.Notice("a", scheduled),
				new Effects.Notice("b", scheduled), new Effects.Notice("idle", free));
		assertThat(tournaments.tick(T0.plusSeconds(5)).notices).isEmpty();

		// their game ends after the cutoff: no new game, and they are free
		Effects ended = tournaments.gameEnded(played(first), CUTOFF);
		assertThat(ended.launches).isEmpty();
		assertThat(ended.notices).containsExactlyInAnyOrder(new Effects.Notice("a", free),
				new Effects.Notice("b", free));

		// a client that connects again hears it again
		tournaments.lobby(clients.disconnect("a").lobby(), CUTOFF);
		assertThat(tournaments.lobby(clients.connect("a").lobby(), CUTOFF).notices)
			.containsExactly(new Effects.Notice("a", free));
	}

	@Test
	void aFreeClientStaysFreeEvenIfAShortTournamentCouldStillFit() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		tournaments.scheduleUpdate(T, null, null, YOLO, T0);

		// both are free at once; a bullet tournament whose cutoff has not passed gives them no game
		UUID id = view(tournaments.create(new TournamentSettings("bullet", Format.DOUBLE_ROUND_ROBIN, 60_000L, 0L, null,
				null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);

		assertThat(tournaments.start(id, YOLO, T0).launches).isEmpty();
	}

	@Test
	void atTTheClientsAreToldToUpdateAndNoGameStartsAnyMore() {
		UUID id = started("now");
		tournaments.scheduleUpdate(T, null, "0.10.0", YOLO, T0);

		Effects now = tournaments.updateNow(T);

		assertThat(now.updateNow).isTrue();
		assertThat(now.notices).containsExactly(new Effects.Notice(null,
				new Maintenance(Maintenance.Phase.UPDATE, T, "0.10.0", T.plus(Duration.ofMinutes(2)))));
		assertThat(now.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class,
					write -> assertThat(write.update().state()).isEqualTo(SiteUpdate.State.UPDATING));
		assertThat(((UpdateView) tournaments.siteUpdate(T).reply()).update().state())
			.isEqualTo(SiteUpdate.State.UPDATING);
		// the game still running is not waited for: the stop interrupts it (F06)
		assertThat(view(tournaments.view(id)).games()).anyMatch(pairing -> pairing.status() == Pairing.Status.PLAYING);
		assertThat(tournaments.updateNow(T).updateNow).isFalse();
		assertThat(tournaments.scheduleUpdate(T.plusSeconds(600), null, null, YOLO, T).failure().status())
			.isEqualTo(409);
	}

	@Test
	void theStartAfterTheUpdateEndsItAndAScheduledOneKeepsItsTimer() {
		var update = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.UPDATING, T, null, null, "peter", T0, null, null);
		var restart = new Effects();

		tournaments.restoreUpdate(update, T.plusSeconds(70), restart);

		assertThat(restart.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class, write -> {
				assertThat(write.update().state()).isEqualTo(SiteUpdate.State.DONE);
				assertThat(write.update().finishedAt()).isEqualTo(T.plusSeconds(70));
			});
		assertThat(((UpdateView) tournaments.siteUpdate(T.plusSeconds(80)).reply()).update().outcome()).isEqualTo("done");
		assertThat(((UpdateView) tournaments.siteUpdate(T.plus(Duration.ofHours(2))).reply()).update()).isNull();

		var other = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var timer = new Effects();
		other.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, null, null, "peter", T0,
				null, null), T0, timer);
		assertThat(timer.updateTimerChanged).isTrue();
		assertThat(timer.updateAt).isEqualTo(T);

		var late = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var afterT = new Effects();
		late.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T, null, null, "peter", T0,
				null, null), T.plusSeconds(30), afterT);
		assertThat(afterT.updateTimerChanged).as("a start after T does not stop the server again").isFalse();
		assertThat(afterT.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class,
					write -> assertThat(write.update().state()).isEqualTo(SiteUpdate.State.DONE));
	}

	@Test
	void earlyAccessDrainsEveryTournamentAndUpdatesOnceNoGameRuns() {
		UUID id = started("early");
		GameSetup first = lastStart.launches.getFirst().setup();
		Instant found = T0.plusSeconds(60);

		Effects drained = tournaments.earlyAccess("0.11.0", "0.10.0", found);

		// T is the estimate of the longest running game: 5 min + 3 s gives 16 minutes, plus a minute
		Instant estimate = found.plus(Duration.ofMinutes(17));
		assertThat(drained.updateTimerChanged).isTrue();
		assertThat(drained.updateAt).as("early access has no T of its own").isNull();
		assertThat(drained.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class, write -> {
				assertThat(write.update().earlyAccess()).isTrue();
				assertThat(write.update().at()).isEqualTo(estimate);
				assertThat(write.update().serverVersion()).isEqualTo("0.11.0");
			});
		UpdateView.Update pending = ((UpdateView) drained.reply()).update();
		assertThat(pending.earlyAccess()).isTrue();
		assertThat(pending.runningGames()).isEqualTo(1);
		assertThat(view(tournaments.view(id)).cutoff()).as("drained at once").isEqualTo(T0.plusSeconds(60));
		assertThat(tournaments.earlyAccess("0.11.0", "0.10.0", found.plusSeconds(60)).writes)
			.as("the same release again changes nothing")
			.isEmpty();
		assertThat(tournaments.tick(found.plusSeconds(5)).updateNow).as("a game still runs").isFalse();

		Instant end = found.plus(Duration.ofMinutes(3));
		Effects ended = tournaments.gameEnded(played(first), end);
		assertThat(ended.launches).as("no new game").isEmpty();

		Effects now = tournaments.tick(end.plusSeconds(1));
		assertThat(now.updateNow).isTrue();
		assertThat(now.updateVersion).isEqualTo("0.11.0");
		assertThat(now.notices).containsExactly(new Effects.Notice(null, new Maintenance(Maintenance.Phase.UPDATE,
				end.plusSeconds(1), "0.10.0", end.plusSeconds(1).plus(Duration.ofMinutes(2)))));
	}

	@Test
	void anUpdateAnAdminScheduledGoesBeforeEarlyAccessAndANewerReleaseReplacesThePendingOne() {
		tournaments.scheduleUpdate(T, "0.11.0", null, YOLO, T0);
		assertThat(tournaments.earlyAccess("0.12.0", null, T0).writes).isEmpty();
		assertThat(((UpdateView) tournaments.siteUpdate(T0).reply()).update().earlyAccess()).isFalse();
		tournaments.cancelUpdate(YOLO, T0);

		tournaments.earlyAccess("0.12.0", null, T0);
		Effects newer = tournaments.earlyAccess("0.12.1", null, T0.plusSeconds(30));
		assertThat(newer.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class,
					write -> assertThat(write.update().serverVersion()).isEqualTo("0.12.1"));

		// with no game running it updates at the next tick
		assertThat(tournaments.tick(T0.plusSeconds(31)).updateVersion).isEqualTo("0.12.1");
		assertThat(tournaments.earlyAccess("0.12.2", null, T0.plusSeconds(40)).writes).as("under way").isEmpty();
	}

	@Test
	void anUndoneVersionFailsTheUpdateAndAPendingEarlyAccessUpdateGoesOnAfterAStart() {
		var update = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.UPDATING, T, "0.11.0", null, "early access",
				T0, null, null, true);
		var restart = new Effects();

		tournaments.restoreUpdate(update, T.plusSeconds(200), restart, "it did not start within 180 s");

		assertThat(restart.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SaveUpdate.class, write -> {
				assertThat(write.update().state()).isEqualTo(SiteUpdate.State.FAILED);
				assertThat(write.update().outcome()).contains("180 s");
			});

		var other = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var pending = new Effects();
		other.restoreUpdate(new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.SCHEDULED, T0, "0.12.0", null,
				"early access", T0, null, null, true), T, pending);
		assertThat(pending.writes).as("not done although its estimate has passed").isEmpty();
		assertThat(other.tick(T).updateVersion).isEqualTo("0.12.0");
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

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
