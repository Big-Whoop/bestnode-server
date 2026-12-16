package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.LimitsChange;
import ch.fahsel.bestnode.protocol.LimitsCheck;
import ch.fahsel.bestnode.protocol.LimitsImpact;
import ch.fahsel.bestnode.protocol.LimitsState;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Changing a client's limits while it is connected (F44, ADR 0060), on the state machine. */
class LimitsWhileConnectedTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-16T10:00:00Z");

	private static final Limits BIG = new Limits(64, 64_000, 100);

	private static final String BOX = "box";

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()),
			new Effects());

	private final Clients clients = new Clients();

	/** The tournaments started so far, each a minute after the one before. */
	private int started;

	/** The opponents entered so far: each plays in one tournament only. */
	private int opponents;

	/** The games running now, as the tests let them end. */
	private final List<GameSetup> running = new ArrayList<>();

	@Test
	void aRaiseIsInForceAtOnceAndStartsTheGamesThatWaitedForRoom() {
		connect(limits(1));
		UUID id = tournament("t", 4);
		assertThat(boxGames()).isEqualTo(1);

		Effects raised = change(limits(2), null, List.of(), null);

		assertThat(state(raised).current().threads()).isEqualTo(2);
		assertThat(state(raised).lowering()).isNull();
		track(raised);
		assertThat(boxGames()).as("the second game starts in the same pass").isEqualTo(2);
		assertThat(id).isNotNull();
	}

	@Test
	void aLoweringThatEverythingFitsIsInForceAtOnceWithoutAChoice() {
		connect(limits(4));
		tournament("t", 4);
		Effects started = tournaments.limits(BOX, new LimitsCheck(UUID.randomUUID(), limits(8)), T0);
		assertThat(impact(started).lowering()).isFalse();

		LimitsImpact check = impact(tournaments.limits(BOX, new LimitsCheck(UUID.randomUUID(), new Limits(4, 1_000, 100)), T0));

		assertThat(check.lowering()).as("4 games of 100 MB fit 1000 MB").isFalse();
		Effects lowered = change(new Limits(4, 1_000, 100), null, List.of(), null);
		assertThat(state(lowered).current().memoryMb()).isEqualTo(1_000);
	}

	@Test
	void aLoweringThatDoesNotFitNamesEveryRunningGameAndWhatMustBeFreed() {
		connect(limits(4));
		tournament("t", 4);

		LimitsImpact check = check(limits(2));

		assertThat(check.lowering()).isTrue();
		assertThat(check.committed().inUse()).isEqualTo(new Footprint(4, 400));
		assertThat(check.committed().games()).isEqualTo(4);
		assertThat(check.now().games()).hasSize(4).noneMatch(LimitsImpact.Game::forced);
		assertThat(check.now().free()).as("memory fits").isEqualTo(new Footprint(2, 0));
		assertThat(check.now().entries()).as("one reservation fits two threads").isEmpty();
		assertThat(check.afterGames().games()).hasSize(4);
		assertThat(check.afterTournaments().tournaments()).extracting(Lowering.Tournament::name).containsExactly("t");
	}

	@Test
	void aChangeWithoutAChoiceOrWithoutACheckIsRefusedWithTheImpact() {
		connect(limits(4));
		tournament("t", 4);

		LimitsImpact noChoice = impact(change(limits(2), null, List.of(), null));
		LimitsImpact noCheck = impact(change(limits(2), Lowering.When.AFTER_GAMES, List.of(), null));

		assertThat(noChoice.refused()).contains("needs a choice");
		assertThat(noCheck.refused()).contains("check");
		assertThat(noCheck.now().games()).hasSize(4);
	}

	@Test
	void nowEndsExactlyTheChosenGamesOnceTheyFreeEnough() {
		connect(limits(4));
		tournament("t", 4);
		LimitsImpact check = check(limits(2));
		List<UUID> games = check.now().games().stream().map(LimitsImpact.Game::gameId).toList();

		LimitsImpact tooFew = impact(change(limits(2), Lowering.When.NOW, games.subList(0, 1), check.requestId()));
		assertThat(tooFew.refused()).contains("do not free enough");

		Effects lowered = change(limits(2), Lowering.When.NOW, games.subList(0, 2), tooFew.requestId());

		assertThat(state(lowered).current().threads()).isEqualTo(2);
		assertThat(lowered.aborts).extracting(Effects.AbortGame::gameId).containsExactlyInAnyOrderElementsOf(games.subList(0, 2));
		assertThat(lowered.aborts).allSatisfy(abort -> {
			assertThat(abort.abort().loser()).isNotNull();
			assertThat(abort.abort().reason()).contains("lowered");
		});
		assertThat(lowered.launches).isEmpty();
	}

	@Test
	void nowAbortsAGameWithBothSeatsOnTheClientSoThatItIsPlayedAgain() {
		clients.connect(BOX, limits(3), engine("sf"), engine("sf2"));
		clients.connect("o1", BIG, Fakes.engine("e", "o1", 500, true));
		tournaments.lobby(clients.lobby(), T0);
		UUID id = view(tournaments.create(settings("t"), YOLO, T0)).id();
		enter(id, BOX, "sf");
		enter(id, BOX, "sf2");
		enter(id, "o1", "e");
		track(tournaments.start(id, YOLO, T0));
		assertThat(boxGames()).isEqualTo(3);
		LimitsImpact check = check(limits(2));
		LimitsImpact.Game both = check.now().games().getFirst();
		assertThat(both.bothSeats()).as("listed first").isTrue();
		assertThat(both.cost()).as("the seats take turns: one thread, both processes' memory")
			.isEqualTo(new Footprint(1, 200));

		Effects lowered = change(limits(2), Lowering.When.NOW, List.of(both.gameId()), check.requestId());

		assertThat(state(lowered).current().threads()).isEqualTo(2);
		assertThat(lowered.aborts).singleElement().satisfies(abort -> {
			assertThat(abort.gameId()).isEqualTo(both.gameId());
			assertThat(abort.abort().loser()).as("no result: played again").isNull();
		});
	}

	@Test
	void afterTheGamesStartsNoGameBeyondTheNewLimitsAndIsDoneWhenTheRunningOnesFit() {
		connect(limits(4));
		tournament("t", 8);
		assertThat(boxGames()).isEqualTo(4);
		LimitsImpact check = check(limits(2));

		Effects lowering = change(limits(2), Lowering.When.AFTER_GAMES, List.of(), check.requestId());

		assertThat(lowering.aborts).isEmpty();
		assertThat(state(lowering).current().threads()).as("in force for new games at once").isEqualTo(2);
		assertThat(state(lowering).lowering().when()).isEqualTo(Lowering.When.AFTER_GAMES);
		Effects first = endBoxGame();
		assertThat(first.launches).as("3 still run, 2 allowed").isEmpty();
		assertThat(first.limitsNotices).isEmpty();
		Effects second = endBoxGame();
		assertThat(second.launches).isEmpty();
		assertThat(second.limitsNotices).singleElement().satisfies(notice -> {
			assertThat(notice.state().lowering()).isNull();
			assertThat(notice.state().current().threads()).isEqualTo(2);
		});
		Effects third = endBoxGame();
		assertThat(third.launches.stream().filter(launch -> involvesBox(launch.setup()))).hasSize(1);
	}

	@Test
	void lowerNowWhileAfterTheGamesIsPendingIsALoweringThatEndsTheChosenGamesAndWithdrawsTheLeavingEntries() {
		connect(limits(3));
		tournament("first", 2);
		UUID second = tournament("second", 2);
		LimitsImpact later = check(limits(1));
		state(change(limits(1), Lowering.When.AFTER_GAMES, List.of(), later.requestId()));

		LimitsImpact check = check(limits(1));

		assertThat(check.lowering()).as("measured against the limits before the pending lowering").isTrue();
		assertThat(check.now().entries()).singleElement()
			.satisfies(entry -> assertThat(entry.tournamentId()).isEqualTo(second));
		List<UUID> chosen = check.now().games().stream().filter(game -> !game.forced())
			.map(LimitsImpact.Game::gameId).toList();
		Effects now = change(limits(1), Lowering.When.NOW, chosen.subList(0, 1), check.requestId());
		assertThat(state(now).lowering()).isNull();
		assertThat(state(now).current().threads()).isEqualTo(1);
		assertThat(active(second)).isFalse();
		assertThat(now.aborts).hasSize(2);
	}

	@Test
	void afterTheTournamentsReplacingAfterTheGamesKeepsTheLimitsInForce() {
		connect(limits(4));
		tournament("t", 8);
		LimitsImpact first = check(limits(2));
		state(change(limits(2), Lowering.When.AFTER_GAMES, List.of(), first.requestId()));
		LimitsImpact second = check(limits(2));

		LimitsState replaced = state(change(limits(2), Lowering.When.AFTER_TOURNAMENTS, List.of(), second.requestId()));

		assertThat(replaced.current().threads()).as("not raised back").isEqualTo(2);
		assertThat(replaced.lowering().when()).isEqualTo(Lowering.When.AFTER_TOURNAMENTS);
	}

	@Test
	void aChangeToOtherLimitsThanTheCheckedOnesIsRefused() {
		connect(limits(4));
		tournament("t", 4);
		LimitsImpact check = check(limits(2));

		assertThat(impact(change(limits(3), Lowering.When.AFTER_GAMES, List.of(), check.requestId())).refused())
			.contains("check");
	}

	@Test
	void afterTheGamesWithdrawsTheLatestEntryOnceItsGameHasEnded() {
		connect(limits(3));
		UUID first = tournament("first", 2);
		UUID second = tournament("second", 2);
		assertThat(boxGames()).as("two in first, one in second").isEqualTo(3);
		LimitsImpact check = check(limits(1));
		assertThat(check.afterGames().entries()).singleElement()
			.satisfies(entry -> assertThat(entry.tournamentId()).isEqualTo(second));

		Effects lowering = change(limits(1), Lowering.When.AFTER_GAMES, List.of(), check.requestId());

		assertThat(lowering.aborts).isEmpty();
		assertThat(active(second)).as("its game still runs").isTrue();
		GameSetup ofSecond = running.stream().filter(game -> game.tournamentId().equals(second) && involvesBox(game))
			.findFirst().orElseThrow();
		running.remove(ofSecond);
		tournaments.gameEnded(played(ofSecond), T0);
		assertThat(active(second)).isFalse();
		assertThat(active(first)).isTrue();
	}

	@Test
	void afterTheTournamentsKeepsTheLimitsRefusesNewEntriesAndIsDoneWhenTheyHaveEnded() {
		connect(limits(4));
		UUID id = tournament("t", 8);
		LimitsImpact check = check(limits(2));

		Effects lowering = change(limits(2), Lowering.When.AFTER_TOURNAMENTS, List.of(), check.requestId());

		assertThat(lowering.aborts).isEmpty();
		assertThat(state(lowering).current().threads()).isEqualTo(4);
		assertThat(state(lowering).lowering().tournaments()).extracting(Lowering.Tournament::id).containsExactly(id);
		UUID next = view(tournaments.create(settings("next"), YOLO, T0)).id();
		assertThat(enter(next, BOX, "sf").failure().reason()).contains("lowering its limits after its running tournaments");
		Effects first = endBoxGame();
		assertThat(first.limitsNotices).as("3 games still run").isEmpty();
		assertThat(first.launches).as("the current limits still hold for the tournament").isNotEmpty();
		List<Effects.LimitsNotice> notices = new ArrayList<>();
		while (boxGames() > 0) {
			notices.addAll(endBoxGame().limitsNotices);
		}
		assertThat(notices).singleElement().satisfies(notice -> {
			assertThat(notice.state().lowering()).isNull();
			assertThat(notice.state().current().threads()).isEqualTo(2);
		});
		assertThat(enter(next, BOX, "sf").failure()).isNull();
	}

	@Test
	void aLoweringAnnouncedOnConnectContinuesWithoutWithdrawingAnything() {
		connect(limits(2));
		tournament("first", 2);
		tournament("second", 2);
		clients.connect(BOX, limits(2), new Lowering(limits(1), Lowering.When.AFTER_TOURNAMENTS), engine("sf"));

		Effects back = tournaments.lobby(clients.lobby(), T0);

		assertThat(back.limitsNotices).singleElement().satisfies(notice -> {
			assertThat(notice.state().current().threads()).isEqualTo(2);
			assertThat(notice.state().lowering().when()).isEqualTo(Lowering.When.AFTER_TOURNAMENTS);
			assertThat(notice.state().lowering().tournaments()).hasSize(2);
		});
		assertThat(back.aborts).isEmpty();
	}

	@Test
	void withoutALoweringAClientBackWithLowerLimitsLosesItsLatestEntryAsInF22() {
		connect(limits(2));
		tournament("first", 2);
		UUID second = tournament("second", 2);
		clients.connect(BOX, limits(1), engine("sf"));

		tournaments.lobby(clients.lobby(), T0);

		assertThat(active(second)).isFalse();
	}

	@Test
	void aChangeThatWouldCostAnEntryNotShownIsRefusedWithAFreshImpact() {
		connect(limits(2));
		tournament("first", 2);
		LimitsImpact check = check(limits(1));
		assertThat(check.afterGames().entries()).isEmpty();
		tournament("second", 2);

		LimitsImpact refused = impact(change(limits(1), Lowering.When.AFTER_GAMES, List.of(), check.requestId()));

		assertThat(refused.refused()).contains("changed meanwhile");
		assertThat(refused.afterGames().entries()).hasSize(1);
	}

	// helpers

	private void connect(Limits limits) {
		clients.connect(BOX, limits, engine("sf"));
		for (int i = 1; i <= 8; i++) {
			clients.connect("o" + i, BIG, Fakes.engine("e", "o" + i, 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	/** A tournament with available opponents: box first, then {@code others} opponents not entered elsewhere yet. */
	private UUID tournament(String name, int others) {
		Instant at = T0.plusSeconds(60L * ++started);
		UUID id = view(tournaments.create(settings(name), YOLO, at)).id();
		assertThat(enter(id, BOX, "sf").failure()).isNull();
		for (int i = 1; i <= others; i++) {
			assertThat(enter(id, "o" + (++opponents), "e").failure()).isNull();
		}
		track(tournaments.start(id, YOLO, at));
		return id;
	}

	private void track(Effects effects) {
		assertThat(effects.failure()).isNull();
		effects.launches.forEach(launch -> running.add(launch.setup()));
	}

	private long boxGames() {
		return running.stream().filter(LimitsWhileConnectedTests::involvesBox).count();
	}

	/** Ends a running game of box, white winning, and tracks the games that start. */
	private Effects endBoxGame() {
		GameSetup game = running.stream().filter(LimitsWhileConnectedTests::involvesBox).findFirst().orElseThrow();
		running.remove(game);
		Effects ended = tournaments.gameEnded(played(game), T0);
		track(ended);
		return ended;
	}

	private LimitsImpact check(Limits limits) {
		return impact(tournaments.limits(BOX, new LimitsCheck(UUID.randomUUID(), limits), T0));
	}

	private Effects change(Limits limits, Lowering.When when, List<UUID> endGames, UUID impact) {
		return tournaments.limits(BOX, new LimitsChange(UUID.randomUUID(), limits, when, endGames, impact), T0);
	}

	/** Whether box's entry in the tournament is still active. */
	private boolean active(UUID id) {
		return view(tournaments.view(id)).entries()
			.stream()
			.filter(entry -> entry.id().equals(BOX + "/sf"))
			.findFirst()
			.orElseThrow()
			.status()
			.equals("active");
	}

	private Effects enter(UUID id, String client, String engine) {
		return tournaments.enter(id, YOLO, null, client, engine, T0);
	}

	private static boolean involvesBox(GameSetup setup) {
		return BOX.equals(setup.white().client()) || BOX.equals(setup.black().client());
	}

	private static Limits limits(int threads) {
		return new Limits(threads, 64_000, 100);
	}

	/** An engine whose game uses one thread and 100 MB. */
	private static EngineDescription engine(String name) {
		return Fakes.engine(name, name + " 1", 500, true).withFootprint(new Footprint(1, 100));
	}

	private static TournamentSettings settings(String name) {
		return new TournamentSettings(name, null, null, null, null, false, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, null);
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static LimitsImpact impact(Effects effects) {
		assertThat(effects.reply()).isInstanceOf(LimitsImpact.class);
		return (LimitsImpact) effects.reply();
	}

	private static LimitsState state(Effects effects) {
		assertThat(effects.reply()).as("%s", effects.reply()).isInstanceOf(LimitsState.class);
		return (LimitsState) effects.reply();
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
