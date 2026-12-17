package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.AwayPlayer;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.RunningGame;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Interrupted games (F06): replacement games, resuming, overtime and the server's stop. */
class InterruptedGamesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	private static final List<PlayedMove> E4 = List.of(new PlayedMove("e2e4", "e4", 59_000, 1_000, 0, null));

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void aGameTheServerInterruptedIsContinuedFirstByAReplacementGame() {
		tournaments.lobby(clients.connect("a", "b", "c").lobby(), T0);
		UUID id = started("a", "b", "c");
		GameSetup first = onlyLaunch(lastStart);

		Effects ended = tournaments.gameEnded(interrupted(first, null), T0);

		assertThat(ended.writes).anySatisfy(write -> assertThat(write).isInstanceOfSatisfying(Effects.SaveGame.class,
				save -> assertThat(save.game().setup().id()).isEqualTo(first.id())));
		assertThat(ended.writes).contains(new Effects.ForgetRunningGame(first.id()));
		GameSetup replacement = onlyLaunch(ended);
		assertThat(replacement.round()).as("before the pending games of later rounds").isEqualTo(first.round());
		assertThat(replacement.startFen()).isEqualTo(AFTER_E4);
		assertThat(replacement.whiteStartMs()).isEqualTo(59_000);
		assertThat(replacement.blackStartMs()).isEqualTo(60_000);
		assertThat(replacement.continues()).isEqualTo(first.id());
		Pairing playing = pairing(id, first.round());
		assertThat(playing.status()).isEqualTo(Pairing.Status.PLAYING);
		assertThat(playing.resume()).as("kept while the replacement is played").isNotNull();

		tournaments.gameEnded(played(replacement, Result.BLACK_WINS), T0);
		assertThat(pairing(id, first.round()).outcome()).isEqualTo(Outcome.BLACK_WINS);
	}

	@Test
	void aReplacementGameThatDoesNotCountStartsFromTheSamePositionAgain() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		UUID id = started("a", "b");
		GameSetup first = onlyLaunch(lastStart);
		GameSetup replacement = onlyLaunch(tournaments.gameEnded(interrupted(first, null), T0));

		Effects notStarted = tournaments.gameEnded(
				new FinishedGame(replacement, null, Termination.ABORTED, "a client left before the assign", List.of(), T0,
						T0, false), T0);

		GameSetup next = onlyLaunch(notStarted);
		Pairing again = pairing(id, first.round());
		assertThat(again.status()).isEqualTo(Pairing.Status.PLAYING);
		assertThat(again.gameId()).isEqualTo(next.id());
		assertThat(next.startFen()).isEqualTo(AFTER_E4);
		assertThat(next.whiteStartMs()).isEqualTo(59_000);
		assertThat(next.continues()).isEqualTo(first.id());
	}

	@Test
	void aReplacementGameLostInACrashBeforeItsFirstWriteStartsFromThePositionAgain() {
		UUID id = UUID.randomUUID();
		var settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		var resume = new Pairing.Resume(AFTER_E4, 59_000, 60_000, null, "the server stopped", true);
		Tournament stored = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						UUID.randomUUID(), resume)));

		var after = new Tournaments(List.of(stored), List.of(), PROPERTIES, UUID::randomUUID, new Effects(),
				T0);

		Effects connected = after.lobby(new Clients().connect("a", "b").lobby(), T0);
		assertThat(connected.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().startFen()).isEqualTo(AFTER_E4);
			assertThat(launch.setup().continues()).isNull();
		});
	}

	@Test
	void aGameThatWaitedForAResumeBeforeF12IsContinuedAtTheFirstStart() {
		UUID id = UUID.randomUUID();
		UUID part = UUID.randomUUID();
		var settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		var waiting = new Pairing.Resume(AFTER_E4, 59_000, 60_000, "b/engine", "b's client did not come back in time",
				false);
		Tournament stored = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.INTERRUPTED, null,
						null, part, waiting)));
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), List.of(), PROPERTIES, UUID::randomUUID, restart, T0);

		assertThat(restart.writes).singleElement().isInstanceOfSatisfying(Effects.SavePairings.class,
				save -> assertThat(save.pairings()).singleElement().satisfies(pairing -> {
					assertThat(pairing.resumable()).isTrue();
					assertThat(pairing.gameId()).isEqualTo(part);
				}));
		Effects connected = after.lobby(new Clients().connect("a", "b").lobby(), T0);
		assertThat(connected.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().startFen()).isEqualTo(AFTER_E4);
			assertThat(launch.setup().whiteStartMs()).isEqualTo(59_000);
			assertThat(launch.setup().continues()).isEqualTo(part);
		});
	}

	@Test
	void theServerStopsTheRunningGamesAndStartsNoOther() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		started("a", "b");
		GameSetup first = onlyLaunch(lastStart);

		Effects stop = tournaments.shutdown();

		assertThat(stop.reply()).isEqualTo(1);
		assertThat(stop.aborts).singleElement().satisfies(abort -> {
			assertThat(abort.gameId()).isEqualTo(first.id());
			assertThat(abort.abort().interrupt()).isTrue();
		});
		assertThat(tournaments.gameEnded(interrupted(first, null), T0).launches).isEmpty();
	}

	@Test
	void aGameLeftBehindByACrashIsContinuedFromItsLastWrittenMove() {
		UUID id = UUID.randomUUID();
		UUID gameId = UUID.randomUUID();
		var settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		Tournament stored = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						gameId)));
		var setup = new GameSetup(gameId, id, "t", "1.1.1", new Fakes.FakePlayer("a", Fakes.engine("a 1.0", 0, false), 0),
				new Fakes.FakePlayer("b", Fakes.engine("b 1.0", 0, false), 0), Notation.START_FEN,
				new TimeControl(60_000, 1_000), 1, false);
		var leftBehind = new RunningGame(setup, T0, AFTER_E4, 59_000, 60_000, E4);
		UUID stale = UUID.randomUUID();
		var other = new RunningGame(new GameSetup(stale, id, "t", "1.1.1", setup.white(), setup.black(),
				Notation.START_FEN, setup.timeControl(), 1, false), T0, Notation.START_FEN, 60_000, 60_000, List.of());
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), List.of(leftBehind, other), PROPERTIES, UUID::randomUUID,
				restart, T0);

		assertThat(restart.writes).anySatisfy(write -> assertThat(write).isInstanceOfSatisfying(Effects.SaveGame.class,
				save -> assertThat(save.game().interruption().byServer()).isTrue()));
		assertThat(restart.writes).contains(new Effects.ForgetRunningGame(gameId), new Effects.ForgetRunningGame(stale));
		Effects connected = after.lobby(new Clients().connect("a", "b").lobby(), T0);
		assertThat(connected.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().startFen()).isEqualTo(AFTER_E4);
			assertThat(launch.setup().continues()).isEqualTo(gameId);
		});
	}

	@Test
	void aReplacementGameWaitsForAnEngineThatIsAwayOnlyUntilTheRestartGraceIsOver() {
		UUID id = UUID.randomUUID();
		UUID gameId = UUID.randomUUID();
		var settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		Tournament stored = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						gameId)));
		var setup = new GameSetup(gameId, id, "t", "1.1.1", new Fakes.FakePlayer("a", Fakes.engine("a 1.0", 0, false), 0),
				new Fakes.FakePlayer("b", Fakes.engine("b 1.0", 0, false), 0), Notation.START_FEN,
				new TimeControl(60_000, 1_000), 1, false);
		var after = new Tournaments(List.of(stored),
				List.of(new RunningGame(setup, T0, AFTER_E4, 59_000, 60_000, E4)), PROPERTIES, UUID::randomUUID,
				new Effects(), T0);

		assertThat(after.lobby(new Clients().connect("a").lobby(), T0).launches)
			.as("b's client may still be on its way back").isEmpty();
		Effects graceOver = after.restartGraceOver(T0.plusSeconds(900));

		// b never came back: the game goes on without it, and its clock decides (F12)
		assertThat(graceOver.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().continues()).isEqualTo(gameId);
			assertThat(launch.setup().black()).isInstanceOf(AwayPlayer.class);
			assertThat(launch.setup().white()).isNotInstanceOf(AwayPlayer.class);
		});
	}

	@Test
	void aPendingGameWaitsForAnEngineNotBackSinceTheRestartUntilTheGraceIsOver() {
		var after = new Tournaments(List.of(pendingAB()), List.of(), PROPERTIES, UUID::randomUUID, new Effects(), T0);
		var lobby = new Clients();

		assertThat(after.lobby(lobby.connect("a").lobby(), T0).launches)
			.as("b's client may still be on its way back: its clock must not run").isEmpty();
		Effects graceOver = after.restartGraceOver(T0.plusSeconds(900));

		// b never came back: the game starts without it, and its clock decides (F12)
		assertThat(graceOver.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().black()).isInstanceOf(AwayPlayer.class);
			assertThat(launch.setup().white()).isNotInstanceOf(AwayPlayer.class);
		});
	}

	@Test
	void aPendingGameStartsWithoutAnEngineThatLeftAgainAfterTheRestart() {
		var after = new Tournaments(List.of(pendingAB()), List.of(), PROPERTIES, UUID::randomUUID, new Effects(), T0);
		var lobby = new Clients();
		after.lobby(lobby.connect("b").lobby(), T0);
		after.lobby(lobby.disconnect("b").lobby(), T0);

		// b was back and went away again: F12 as always, the clock decides
		assertThat(after.lobby(lobby.connect("a").lobby(), T0).launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().black()).isInstanceOf(AwayPlayer.class));
	}

	@Test
	void aClientSignedInWithoutItsEnginesYetIsNotBack() {
		var after = new Tournaments(List.of(pendingAB()), List.of(), PROPERTIES, UUID::randomUUID, new Effects(), T0);
		var lobby = new Clients();
		after.lobby(lobby.connect("a").lobby(), T0);

		assertThat(after.lobby(lobby.signIn("b").lobby(), T0).launches)
			.as("b is reporting its engines: its clock must not run yet").isEmpty();
		assertThat(after.lobby(lobby.connect("b").lobby(), T0).launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().black()).isNotInstanceOf(AwayPlayer.class));
	}

	/** A running tournament as stored, with its one game a - b not started yet. */
	private static Tournament pendingAB() {
		var settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		return new Tournament(UUID.randomUUID(), settings, TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PENDING, null, null,
						null)));
	}

	private Effects lastStart;

	private UUID started(String... clients) {
		UUID id = view(tournaments.create(new TournamentSettings("t", Format.ROUND_ROBIN, null, null, null, null, null,
				null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		for (String client : clients) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, YOLO, T0);
		assertThat(lastStart.failure()).isNull();
		return id;
	}

	private Pairing pairing(UUID id, String label) {
		return view(tournaments.view(id)).games()
			.stream()
			.filter(pairing -> pairing.label().equals(label))
			.findFirst()
			.orElseThrow();
	}

	private static GameSetup onlyLaunch(Effects effects) {
		assertThat(effects.launches).hasSize(1);
		return effects.launches.getFirst().setup();
	}

	/** The game interrupted after 1. e4: by the server, or by the client of {@code by}. */
	private static FinishedGame interrupted(GameSetup setup, Color by) {
		return new FinishedGame(setup, null, Termination.ABORTED, by == null ? "the server restarted" : "gone", E4, T0, T0,
				true, new Interruption(AFTER_E4, 59_000, 60_000, by));
	}

	private static FinishedGame played(GameSetup setup, Result result) {
		return new FinishedGame(setup, result, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
