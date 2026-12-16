package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class GameStoreTests {

	@Autowired
	private GameStore store;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void storesAGameOfAnEngineThatReportedNoId() {
		var nameless = new TestPlayer("w", new EngineDescription("one", null, null, List.of()), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, nameless, new TestPlayer("b", "two"), Notation.START_FEN,
				new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), Instant.now(),
				Instant.now(), true);

		store.save(game).block(Duration.ofSeconds(10));

		assertThat(store.pgn(setup.id()).block(Duration.ofSeconds(10))).contains("[White \"one (w)\"]")
			.doesNotContain("WhiteEngine");
		assertThat(store.games(0, 100).collectList().block(Duration.ofSeconds(10)))
			.extracting(summary -> summary.header().id())
			.contains(setup.id());
	}

	@Test
	void storesWhatEachSideRanWithForItsSetup() {
		var white = new TestPlayer("w", new EngineDescription("sf", "SF 17", null, List.of(), 16L, 1024L, null, null,
				null), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, new Featured(white, new Features("Ryzen 9", 16L, 1024L)),
				new TestPlayer("b", "two"), Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), Instant.now(),
				Instant.now(), true);

		store.save(game).block(Duration.ofSeconds(10));

		assertThat(database.sql("""
				select white_features_known, white_processor, white_threads, white_hash_mb, black_features_known
				from game where id = :id
				""")
			.bind("id", setup.id())
			.map(row -> row.get("white_features_known", Boolean.class) + " " + row.get("white_processor", String.class)
					+ " " + row.get("white_threads", Long.class) + " " + row.get("white_hash_mb", Long.class) + " "
					+ row.get("black_features_known", Boolean.class))
			.one()
			.block(Duration.ofSeconds(10))).as("a side that is away or a test player: unknown")
			.isEqualTo("true Ryzen 9 16 1024 false");
	}

	/** A player that reports what it runs with (F46). */
	private record Featured(Player player, Features features) implements Player {

		@Override
		public String client() {
			return player.client();
		}

		@Override
		public EngineDescription engine() {
			return player.engine();
		}

		@Override
		public Seat seat(UUID gameId, Color color) {
			return player.seat(gameId, color);
		}
	}

	@Test
	void storesTheNameEachSideWasShownUnder() {
		var named = new TestPlayer("w", new EngineDescription("k7m2q9xd", "Integral v8", null, List.of(), null,
				null, null, "Integral (MultiPV 2)", null), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, named, new TestPlayer("b", "two"), Notation.START_FEN,
				new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), Instant.now(),
				Instant.now(), true);

		store.save(game).block(Duration.ofSeconds(10));

		assertThat(store.games(0, 100).collectList().block(Duration.ofSeconds(10)))
			.filteredOn(summary -> summary.header().id().equals(setup.id()))
			.singleElement()
			.satisfies(summary -> {
				assertThat(summary.header().white().displayName()).isEqualTo("Integral (MultiPV 2)");
				assertThat(summary.header().white().idName()).isEqualTo("Integral v8");
				assertThat(summary.header().black().displayName()).isEqualTo("two 1.0");
			});
	}

	@Test
	void storesWhenTheFirstClockStartedAndReadsItBack() {
		var setup = new GameSetup(UUID.randomUUID(), 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				Notation.START_FEN, new TimeControl(60_000, 0));
		Instant assigned = Instant.parse("2026-12-14T10:00:00Z");
		Instant playStarted = Instant.parse("2026-12-14T10:00:25Z");
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), assigned,
				Instant.parse("2026-12-14T10:05:00Z"), true, null, List.of(), false, playStarted);

		store.save(game).block(Duration.ofSeconds(10));

		var header = store.game(setup.id()).block(Duration.ofSeconds(10)).summary().header();
		assertThat(header.startedAt()).isEqualTo(assigned);
		assertThat(header.playStartedAt()).isEqualTo(playStarted);
	}

	@Test
	void storesTheMachineLoadOfEachSideAndReadsItBack() {
		var setup = new GameSetup(UUID.randomUUID(), 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), Instant.now(),
				Instant.now(), true);

		store.save(game, new MachineLoad(4, null)).block(Duration.ofSeconds(10));

		assertThat(store.pgn(setup.id()).block(Duration.ofSeconds(10))).contains("[WhiteLoad \"4\"]")
			.doesNotContain("BlackLoad");
		assertThat(store.game(setup.id()).block(Duration.ofSeconds(10)).summary().load())
			.isEqualTo(new MachineLoad(4, null));
	}

	@Test
	void storesTheMovesWithTheirAnalysisAndReadsThemBack() {
		var setup = new GameSetup(UUID.randomUUID(), 2, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				Notation.START_FEN, new TimeControl(60_000, 1_000));
		var line = new AnalysisLine(1, 20, 31, new Score(null, -3, Score.Bound.UPPER), 1_000L, 2_000L, 300L,
				List.of("e2e4", "e7e5"), List.of("e4", "e5"));
		var moves = List.of(new PlayedMove("e2e4", "e4", 60_000, 1_000, 20, new Analysis(0, Color.WHITE, List.of(line))),
				new PlayedMove("e7e5", "e5", 59_500, 1_500, 0, null, 120, 120));
		var game = new FinishedGame(setup, Result.DRAW, Termination.ABANDONED, "x", moves,
				Instant.parse("2026-12-12T10:00:00Z"), Instant.parse("2026-12-12T10:01:00Z"), true);

		store.save(game).block(Duration.ofSeconds(10));

		StoredGame stored = store.game(setup.id()).block(Duration.ofSeconds(10));
		assertThat(stored.moves()).isEqualTo(moves);
		assertThat(stored.summary().moves()).isEqualTo(2);
		assertThat(stored.summary().header())
			.isEqualTo(new GameHeader(setup.id(), 2, new Competitor("w", "one", "one 1.0"),
					new Competitor("b", "two", "two 1.0"), Notation.START_FEN, new TimeControl(60_000, 1_000),
					Instant.parse("2026-12-12T10:00:00Z")));
		assertThat(stored.summary().result()).isEqualTo(Result.DRAW);
		assertThat(stored.summary().termination()).isEqualTo(Termination.ABANDONED);
		assertThat(store.game(UUID.randomUUID()).blockOptional(Duration.ofSeconds(10))).isEmpty();
	}

	@Test
	void storesTheAdjudicationRulesAndTheTerminationAdjudication() {
		var rules = new Adjudication(new Adjudication.DrawRule(34, 8, 20, true), new Adjudication.WinRule(3, 600, false),
				200);
		var setup = new GameSetup(UUID.randomUUID(), null, "Cup", "1.1.1", new TestPlayer("w", "one"),
				new TestPlayer("b", "two"), Notation.START_FEN, new TimeControl(60_000, 0), 1, false, null, null, null,
				ch.fahsel.bestnode.protocol.Variant.STANDARD, rules);
		var game = new FinishedGame(setup, Result.DRAW, Termination.ADJUDICATION, "move limit: 200 moves", List.of(),
				Instant.parse("2026-12-13T10:00:00Z"), Instant.parse("2026-12-13T10:01:00Z"), true);

		store.save(game).block(Duration.ofSeconds(10));

		StoredGame stored = store.game(setup.id()).block(Duration.ofSeconds(10));
		assertThat(stored.summary().header().adjudication()).isEqualTo(rules);
		assertThat(stored.summary().termination()).isEqualTo(Termination.ADJUDICATION);
		assertThat(stored.summary().reason()).isEqualTo("move limit: 200 moves");
		assertThat(store.pgn(setup.id()).block(Duration.ofSeconds(10))).contains("[Termination \"adjudication\"]");
	}
}
