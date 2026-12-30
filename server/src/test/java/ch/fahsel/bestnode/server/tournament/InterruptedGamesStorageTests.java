package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Adjudication;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.GameStore;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.RunningGame;
import ch.fahsel.bestnode.server.game.RunningGameStore;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Interrupted games in the database (F06): a running game is written move by move, left behind by a crash,
 * continued as a replacement game after the start, and its interrupted part is stored without a result.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class InterruptedGamesStorageTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	@Autowired
	TournamentRepository repository;

	@Autowired
	RunningGameStore running;

	@Autowired
	GameStore games;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	/** F53: an update waits until a held game and all its moves are written. */
	@Test
	void aHeldGameIsWrittenOnlyWithAllItsMoves() {
		UUID gameId = UUID.randomUUID();
		UUID id = UUID.randomUUID();
		var settings = new TournamentSettings("Held " + id, Format.ROUND_ROBIN, 60_000L, 0L, 1, false, null, null, 64,
				List.of(), RoundMode.AVAILABLE_OPPONENTS);
		repository.write(List.of(new Effects.SaveTournament(new Tournament(id, settings, TournamentStatus.FINISHED, T0, T0,
				T0, List.of(), List.of())))).block(WAIT);
		var setup = new GameSetup(gameId, id, settings.name(), "1.1.1",
				new Fakes.FakePlayer("a", Fakes.engine("a 1.0", 0, false), 1),
				new Fakes.FakePlayer("b", Fakes.engine("b 1.0", 0, false), 1), Notation.START_FEN, settings.timeControl(),
				1, false);
		assertThat(running.held(setup, T0, 0).block(WAIT)).as("not started in the database").isFalse();
		running.started(setup, T0).block(WAIT);
		assertThat(running.held(setup, T0, 1).block(WAIT)).as("its move is missing").isFalse();
		running.moved(setup, new GameEvent.MoveMade(gameId, 1, Color.WHITE,
				new PlayedMove("e2e4", "e4", 58_000, 2_000, 0, null), "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
				58_000, 60_000)).block(WAIT);
		assertThat(running.held(setup, T0, 1).block(WAIT)).isTrue();
		repository.write(List.of(new Effects.ForgetRunningGame(gameId))).block(WAIT);
	}

	/** F53: the pause for an update outlasts restarts, with the clients that were connected when it began. */
	@Test
	void thePauseForAnUpdateAndItsMinimumProtocolAreKept() {
		var hold = new UpdateHold(UpdateHold.Kind.MAINTENANCE, T0, T0.plusSeconds(600), Set.of("u/a", "u/\"b\""), null);
		repository.write(List.of(new Effects.SaveHold(hold))).block(WAIT);
		assertThat(repository.pauses().block(WAIT).hold()).isEqualTo(hold);
		UpdateHold lifted = hold.lifted(T0.plusSeconds(60));
		repository.write(List.of(new Effects.SaveHold(lifted))).block(WAIT);
		assertThat(repository.pauses().block(WAIT).hold()).isEqualTo(lifted);
		repository.write(List.of(new Effects.SaveHold(null))).block(WAIT);
		assertThat(repository.pauses().block(WAIT).hold()).isNull();

		var update = new SiteUpdate(UUID.randomUUID(), SiteUpdate.State.CANCELLED, T0, "1.1.0", null, "root",
				Instant.now().plusSeconds(3600), null, T0, false, "0.14");
		repository.write(List.of(new Effects.SaveUpdate(update))).block(WAIT);
		assertThat(repository.latestUpdate().block(WAIT).minimumProtocol()).isEqualTo("0.14");
	}

	@Test
	void aGameWrittenMoveByMoveIsContinuedAfterACrashAndItsPartIsStored() {
		UUID id = UUID.randomUUID();
		UUID gameId = UUID.randomUUID();
		var settings = new TournamentSettings("Crash " + id, Format.ROUND_ROBIN, 60_000L, 0L, 1, false, null, null, 64, List.of(), RoundMode.AVAILABLE_OPPONENTS);
		var a = new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null);
		var b = new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null);
		var playing = new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
				gameId);
		var tournament = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null, List.of(a, b),
				List.of(playing));
		repository.write(List.of(new Effects.SaveTournament(tournament), new Effects.SaveEntry(id, a),
				new Effects.SaveEntry(id, b), new Effects.SavePairings(id, List.of(playing)))).block(WAIT);
		var setup = new GameSetup(gameId, id, settings.name(), "1.1.1",
				new Fakes.FakePlayer("a", Fakes.engine("a 1.0", 0, false), 1),
				new Fakes.FakePlayer("b", Fakes.engine("b 1.0", 0, false), 1), Notation.START_FEN, settings.timeControl(),
				1, false);
		String afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";
		var e4 = new PlayedMove("e2e4", "e4", 58_000, 2_000, 0, null);

		running.started(setup, T0).block(WAIT);
		running.moved(setup, new GameEvent.MoveMade(gameId, 1, Color.WHITE, e4, afterE4, 58_000, 60_000)).block(WAIT);
		RunningGame leftBehind = repository.leftBehind()
			.block(WAIT)
			.stream()
			.filter(game -> game.setup().id().equals(gameId))
			.findFirst()
			.orElseThrow();

		assertThat(leftBehind.fen()).isEqualTo(afterE4);
		assertThat(leftBehind.whiteMs()).isEqualTo(58_000);
		assertThat(leftBehind.moves()).containsExactly(e4);
		assertThat(leftBehind.setup().white().label()).isEqualTo("a 1.0 (a)");

		var restart = new Effects();
		var tournaments = new Tournaments(List.of(tournament), List.of(leftBehind),
				new TournamentProperties(64, 10_000), UUID::randomUUID, restart, T0);
		repository.write(restart.writes).block(WAIT);

		assertThat(repository.leftBehind().block(WAIT)).noneMatch(game -> game.setup().id().equals(gameId));
		Pairing interrupted = repository.load()
			.block(WAIT)
			.stream()
			.filter(candidate -> candidate.id().equals(id))
			.findFirst()
			.orElseThrow()
			.pairings()
			.getFirst();
		assertThat(interrupted.status()).isEqualTo(Pairing.Status.INTERRUPTED);
		assertThat(interrupted.gameId()).isEqualTo(gameId);
		assertThat(interrupted.resume()).isEqualTo(new Pairing.Resume(afterE4, 58_000, 60_000, null, "the server stopped",
				true, 1, 0));
		var part = games.game(gameId).block(WAIT);
		assertThat(part.summary().result()).isNull();
		assertThat(part.summary().termination()).isEqualTo(Termination.ABORTED);
		assertThat(part.summary().reason()).isEqualTo("the server stopped");
		assertThat(part.moves()).containsExactly(e4);
		assertThat(games.pgn(gameId).block(WAIT)).contains("[Result \"*\"]", "{Interrupted: the server stopped}");

		Effects connected = tournaments.lobby(new Fakes.Clients().connect("a", "b").lobby(), T0);
		GameSetup replacement = connected.launches.getFirst().setup();
		repository.write(List.of(new Effects.SaveGame(new FinishedGame(replacement, Result.BLACK_WINS,
				Termination.NORMAL, "checkmate", List.of(), T0, T0, true)))).block(WAIT);

		var stored = games.game(replacement.id()).block(WAIT).summary();
		assertThat(stored.header().continues()).isEqualTo(gameId);
		assertThat(stored.header().startFen()).isEqualTo(afterE4);
		assertThat(stored.header().whiteStartMs()).isEqualTo(58_000);
		assertThat(games.game(gameId).block(WAIT).summary().continuedBy()).isEqualTo(replacement.id());
		assertThat(games.pgn(replacement.id()).block(WAIT)).contains("[FEN \"" + afterE4 + "\"]",
				"{Continues the interrupted game " + gameId + "}");

		// Leaves no running tournament behind for the other tests on this database.
		repository.write(List.of(new Effects.SaveTournament(new Tournament(id, settings, TournamentStatus.FINISHED, T0, T0,
				T0, List.of(a, b), List.of(playing))))).block(WAIT);
	}

	@Test
	void aChess960GameIsContinuedAsAChess960GameWithItsCastlingRights() {
		UUID id = UUID.randomUUID();
		UUID gameId = UUID.randomUUID();
		String start = Chess960.startFen(105);
		var settings = new TournamentSettings("Fischer crash " + id, Format.ROUND_ROBIN, 60_000L, 0L, 1, false, null,
				null, 64, List.of(), RoundMode.AVAILABLE_OPPONENTS, Variant.CHESS960, List.of(105));
		var a = new Entry("a", "engine", "a 1", 1, Entry.Status.ACTIVE, null, null, T0, null);
		var b = new Entry("b", "engine", "b 1", 2, Entry.Status.ACTIVE, null, null, T0, null);
		var playing = new Pairing(1, 1, 1, "a/engine", "b/engine", start, Pairing.Status.PLAYING, null, null, gameId);
		var tournament = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null, List.of(a, b),
				List.of(playing));
		repository.write(List.of(new Effects.SaveTournament(tournament), new Effects.SaveEntry(id, a),
				new Effects.SaveEntry(id, b), new Effects.SavePairings(id, List.of(playing)))).block(WAIT);
		var setup = new GameSetup(gameId, id, settings.name(), "1.1.1",
				new Fakes.FakePlayer("a", Fakes.chess960Engine("a 1"), 1),
				new Fakes.FakePlayer("b", Fakes.chess960Engine("b 1"), 1), start, settings.timeControl(), 1, false, null,
				null, null, Variant.CHESS960);
		// White's king and rook h1 castle by g1h1 once f1 is free; the rights stay as they were
		String afterNg3 = "qnrbbnkr/pppppppp/8/8/8/6N1/PPPPPPPP/QNRBB1KR b KQkq - 1 1";
		var ng3 = new PlayedMove("f1g3", "Ng3", 58_000, 2_000, 0, null);

		running.started(setup, T0).block(WAIT);
		running.moved(setup, new GameEvent.MoveMade(gameId, 1, Color.WHITE, ng3, afterNg3, 58_000, 60_000)).block(WAIT);
		RunningGame leftBehind = repository.leftBehind()
			.block(WAIT)
			.stream()
			.filter(game -> game.setup().id().equals(gameId))
			.findFirst()
			.orElseThrow();
		assertThat(leftBehind.setup().variant()).isEqualTo(Variant.CHESS960);

		var restart = new Effects();
		var tournaments = new Tournaments(List.of(tournament), List.of(leftBehind), new TournamentProperties(64, 10_000),
				UUID::randomUUID, restart, T0);
		repository.write(restart.writes).block(WAIT);
		Effects connected = tournaments.lobby(new Fakes.Clients().connect("a", Fakes.chess960Engine("a 1"))
			.connect("b", Fakes.chess960Engine("b 1"))
			.lobby(), T0);
		GameSetup replacement = connected.launches.getFirst().setup();

		assertThat(replacement.variant()).isEqualTo(Variant.CHESS960);
		assertThat(replacement.startFen()).isEqualTo(afterNg3);
		repository.write(List.of(new Effects.SaveGame(new FinishedGame(replacement, Result.DRAW, Termination.NORMAL,
				"stalemate", List.of(), T0, T0, true)))).block(WAIT);
		assertThat(games.game(replacement.id()).block(WAIT).summary().header().variant()).isEqualTo(Variant.CHESS960);
		assertThat(games.game(gameId).block(WAIT).summary().header().variant()).isEqualTo(Variant.CHESS960);
		assertThat(games.pgn(replacement.id()).block(WAIT)).contains("[Variant \"Chess960\"]",
				"[FEN \"" + afterNg3 + "\"]");

		repository.write(List.of(new Effects.SaveTournament(new Tournament(id, settings, TournamentStatus.FINISHED, T0, T0,
				T0, List.of(a, b), List.of(playing))))).block(WAIT);
	}

	@Test
	void anInterruptedGameKeepsItsAdjudicationRulesAndItsReplacementGetsThem() {
		UUID id = UUID.randomUUID();
		UUID gameId = UUID.randomUUID();
		var rules = new Adjudication(new Adjudication.DrawRule(34, 8, 20, false), null, 200);
		var settings = new TournamentSettings("Adjudicated crash " + id, Format.ROUND_ROBIN, 60_000L, 0L, 1, false, null,
				null, 64, List.of(), RoundMode.AVAILABLE_OPPONENTS, Variant.STANDARD, List.of(), rules);
		var a = new Entry("a", "engine", "a 1", 1, Entry.Status.ACTIVE, null, null, T0, null);
		var b = new Entry("b", "engine", "b 1", 2, Entry.Status.ACTIVE, null, null, T0, null);
		var playing = new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
				gameId);
		var tournament = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null, List.of(a, b),
				List.of(playing));
		repository.write(List.of(new Effects.SaveTournament(tournament), new Effects.SaveEntry(id, a),
				new Effects.SaveEntry(id, b), new Effects.SavePairings(id, List.of(playing)))).block(WAIT);
		var setup = new GameSetup(gameId, id, settings.name(), "1.1.1",
				new Fakes.FakePlayer("a", Fakes.engine("a 1", 1, false), 1),
				new Fakes.FakePlayer("b", Fakes.engine("b 1", 1, false), 1), Notation.START_FEN, settings.timeControl(), 1, false, null, null, null,
				Variant.STANDARD, rules);
		String afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";
		var e4 = new PlayedMove("e2e4", "e4", 58_000, 2_000, 0, null);

		running.started(setup, T0).block(WAIT);
		running.moved(setup, new GameEvent.MoveMade(gameId, 1, Color.WHITE, e4, afterE4, 58_000, 60_000)).block(WAIT);
		RunningGame leftBehind = repository.leftBehind()
			.block(WAIT)
			.stream()
			.filter(game -> game.setup().id().equals(gameId))
			.findFirst()
			.orElseThrow();
		assertThat(leftBehind.setup().adjudication()).isEqualTo(rules);

		var restart = new Effects();
		var tournaments = new Tournaments(List.of(tournament), List.of(leftBehind), new TournamentProperties(64, 10_000),
				UUID::randomUUID, restart, T0);
		repository.write(restart.writes).block(WAIT);
		Effects connected = tournaments.lobby(new Fakes.Clients().connect("a", Fakes.engine("a 1", 1, false))
			.connect("b", Fakes.engine("b 1", 1, false))
			.lobby(), T0);

		assertThat(connected.launches.getFirst().setup().adjudication()).isEqualTo(rules);
		assertThat(games.game(gameId).block(WAIT).summary().header().adjudication()).isEqualTo(rules);

		repository.write(List.of(new Effects.SaveTournament(new Tournament(id, settings, TournamentStatus.FINISHED, T0, T0,
				T0, List.of(a, b), List.of(playing))))).block(WAIT);
	}
}
