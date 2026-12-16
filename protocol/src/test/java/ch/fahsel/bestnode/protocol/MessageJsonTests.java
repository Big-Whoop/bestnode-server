package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

class MessageJsonTests {

	private static final UUID GAME = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

	private final JsonMapper json = JsonMapper.builder().build();

	private static final Limits LIMITS = new Limits(16, 65_536, 25);

	static Stream<Message> everyType() {
		return Stream.of(new Hello(Version.current(), "bestnode-client 0.1.0", "laptop", "t".repeat(32)),
				new Hello(Version.current(), "bestnode-server 0.1.0", null, null),
				new Engines(List.of(new EngineDescription("stockfish", "Stockfish 17", "the Stockfish developers",
						List.of(new UciOption.Check("Ponder", false), new UciOption.Spin("Hash", 16, 1, 33554432),
								new UciOption.Combo("Style", "Normal", List.of("Solid", "Normal", "Risky")),
								new UciOption.Button("Clear Hash"), new UciOption.Text("Debug Log File", "")))),
						LIMITS),
				new Engines(List.of(new EngineDescription("sf", "Stockfish 17", null, List.of()),
						new EngineDescription("lc0", "Lc0 v0.32.1", null, List.of())), LIMITS),
				new Engines(List.of(new EngineDescription("sf", "Stockfish 17", null, List.of(), 8L, 256L,
						new AutoJoin(List.of(Variant.STANDARD, Variant.CHESS960), 30, 600, 4, AutoJoin.Ponder.ANY,
								List.of("round-robin"), 200, List.of("peter")), null, new Footprint(8, 300)),
						new EngineDescription("lc0", "Lc0 v0.32.1", null, List.of(), null, null,
								new AutoJoin(null, null, null, null, null, null, null, null), null, null)), LIMITS),
				new Engines(List.of(new EngineDescription("k7m2q9xd", "Stockfish 17", null, List.of(), null, null, null,
						"Stockfish 17 (2)", null)), LIMITS),
				new Assign(GAME, Color.WHITE, "stockfish", Notation.START_FEN, new TimeControl(60_000, 1_000),
						"stockfish (other-box)"),
				new Assign(GAME, Color.BLACK, "stockfish", Notation.START_FEN, new TimeControl(60_000, 1_000),
						"stockfish (other-box)", 3, true, "Winter cup", "2.1.2"),
				new Assign(GAME, Color.WHITE, "stockfish", "8/8/4k3/8/8/4K3/4P3/8 w - - 0 60", new TimeControl(60_000, 1_000),
						"stockfish (other-box)", 1, false, "Winter cup", "2.1.2", 31_250L, 27_900L),
				new Ready(GAME, Color.BLACK), new Go(GAME, Color.BLACK, List.of("e2e4"), 59_000, 60_000, 1_000, 1_000),
				new Info(GAME, Color.BLACK, 1, 1, 20, 28, new Score(-31, null, Score.Bound.LOWER), 1_000_000L,
						900_000L, 1_100L, List.of("e7e5", "g1f3")),
				new Info(GAME, Color.WHITE, 2, null, null, null, new Score(null, 3, null), null, null, null, null),
				new Info(GAME, Color.WHITE, 3, 2, 12, null, new Score(25, null, null), null, null, null,
						List.of("g1f3"), true),
				new Info(GAME, Color.WHITE, 4, 1, 42, 33, new Score(0, null, null, new Wdl(4, 992, 4)), 35_790_923L,
						40_259_755L, 889L, List.of("g3g4")),
				new BestMove(GAME, Color.BLACK, "e7e5", 1_234), new BestMove(GAME, Color.BLACK, "e7e5", 1_234, "g1f3"),
				new End(GAME, Color.WHITE, null, Termination.ABORTED, "tournament cancelled"), new Stop(GAME, Color.WHITE),
				new Hold(GAME, Color.BLACK),
				new End(GAME, Color.WHITE, Result.DRAW, Termination.TIME_FORFEIT, "white's flag fell"),
				new End(GAME, Color.BLACK, Result.DRAW, Termination.ADJUDICATION, "move limit: 200 moves"),
				new End(GAME, Color.BLACK, null, null, "engine exited"), new Ping(7), new Pong(7),
				new Maintenance(Maintenance.Phase.SCHEDULED, Instant.parse("2026-12-20T02:00:00Z"), "0.10.0",
						Instant.parse("2026-12-20T02:02:00Z")),
				new Maintenance(Maintenance.Phase.CANCELLED, Instant.parse("2026-12-20T02:00:00Z"), null, null),
				new Engines(List.of(), LIMITS, new Lowering(new Limits(8, 16_384, 25), Lowering.When.AFTER_TOURNAMENTS)),
				new Engines(List.of(), LIMITS, null, "AMD Ryzen 9 7950X 16-Core Processor"),
				new LimitsCheck(GAME, new Limits(8, 16_384, 25)),
				new LimitsChange(GAME, new Limits(8, 16_384, 25), Lowering.When.NOW, List.of(GAME), GAME),
				new LimitsChange(GAME, new Limits(32, 65_536, 25), null, List.of(), null),
				new LimitsState(GAME, LIMITS, new Lowering(new Limits(8, 16_384, 25), Lowering.When.AFTER_TOURNAMENTS,
						List.of(new Lowering.Tournament(GAME, "Cup A")))),
				new LimitsState(null, LIMITS, null),
				new LimitsImpact(GAME, new Limits(8, 16_384, 25), true,
						new LimitsImpact.Committed(new Footprint(12, 18_000), new Footprint(2, 600), new Footprint(0, 0),
								new Footprint(0, 0), 5, 2),
						new LimitsImpact.Choice(List.of(new LimitsImpact.Game(GAME, GAME, "Cup A", "4.2", "obsidian",
								"Stockfish 17", Instant.parse("2026-12-16T09:00:00Z"), new Footprint(4, 4_100),
								new Footprint(0, 0), false, false)),
								List.of(new LimitsImpact.Entry(GAME, "Cup B", "obsidian", 6)), List.of(),
								new Footprint(4, 2_400), new Footprint(0, 0)),
						new LimitsImpact.Choice(List.of(), List.of(), List.of(), null, null),
						new LimitsImpact.Choice(List.of(), List.of(), List.of(new Lowering.Tournament(GAME, "Cup A")),
								null, null),
						null));
	}

	@ParameterizedTest
	@MethodSource("everyType")
	void roundTrips(Message message) {
		String text = json.writeValueAsString(message);

		assertThat(json.readValue(text, Message.class)).isEqualTo(message);
	}

	@Test
	void writesTheFieldNamesOfTheSpec() {
		assertThat(json.writeValueAsString(new BestMove(GAME, Color.WHITE, "e2e4", 5)))
			.isEqualTo("{\"type\":\"bestmove\",\"gameId\":\"" + GAME
					+ "\",\"color\":\"white\",\"move\":\"e2e4\",\"engineTimeMs\":5}");
		assertThat(json.writeValueAsString(new End(GAME, Color.BLACK, Result.WHITE_WINS, Termination.NORMAL, "mate")))
			.contains("\"type\":\"end\"", "\"result\":\"1-0\"", "\"termination\":\"normal\"");
		assertThat(json.writeValueAsString(new Hold(GAME, Color.WHITE)))
			.isEqualTo("{\"type\":\"hold\",\"gameId\":\"" + GAME + "\",\"color\":\"white\"}");
		assertThat(json.writeValueAsString(new Maintenance(Maintenance.Phase.UPDATE, Instant.parse("2026-12-20T02:00:00Z"),
				"0.10.0", Instant.parse("2026-12-20T02:02:00Z"))))
			.isEqualTo("{\"type\":\"maintenance\",\"phase\":\"update\",\"at\":\"2026-12-20T02:00:00Z\","
					+ "\"client\":\"0.10.0\",\"reconnectAt\":\"2026-12-20T02:02:00Z\"}");
		assertThat(json.writeValueAsString(new LimitsChange(GAME, new Limits(8, 16_384, 25), Lowering.When.AFTER_GAMES,
				List.of(), null)))
			.isEqualTo("{\"type\":\"limitsChange\",\"requestId\":\"" + GAME
					+ "\",\"limits\":{\"threads\":8,\"memoryMb\":16384,\"autoJoinPercent\":25},\"when\":\"after-games\","
					+ "\"endGames\":[]}");
		assertThat(json.writeValueAsString(new LimitsState(null, LIMITS, null)))
			.isEqualTo("{\"type\":\"limitsState\",\"current\":{\"threads\":16,\"memoryMb\":65536,\"autoJoinPercent\":25}}");
		assertThat(json.writeValueAsString(new UciOption.Spin("Hash", 16, 1, 1024)))
			.isEqualTo("{\"type\":\"spin\",\"name\":\"Hash\",\"default\":16,\"min\":1,\"max\":1024}");
		assertThat(json.writeValueAsString(new Hello(Version.current(), "x", null, null))).doesNotContain("token");
		assertThat(json.writeValueAsString(new Score(0, null, null, new Wdl(4, 992, 4))))
			.isEqualTo("{\"cp\":0,\"wdl\":{\"win\":4,\"draw\":992,\"loss\":4}}");
		assertThat(json.writeValueAsString(new Score(25, null, null))).isEqualTo("{\"cp\":25}");
	}

	@Test
	void readsMessagesOfAnOlderMinorVersion() {
		Message assign = json.readValue("{\"type\":\"assign\",\"gameId\":\"" + GAME
				+ "\",\"color\":\"white\",\"engine\":\"sf\",\"startFen\":\"" + Notation.START_FEN
				+ "\",\"timeControl\":{\"initialMs\":1000,\"incrementMs\":0},\"opponent\":\"x\"}", Message.class);
		Message bestMove = json.readValue(
				"{\"type\":\"bestmove\",\"gameId\":\"" + GAME + "\",\"color\":\"white\",\"move\":\"e2e4\",\"engineTimeMs\":5}",
				Message.class);

		assertThat(assign).isInstanceOfSatisfying(Assign.class, read -> {
			assertThat(read.lines()).isEqualTo(1);
			assertThat(read.pondering()).isFalse();
		});
		assertThat(bestMove).isEqualTo(new BestMove(GAME, Color.WHITE, "e2e4", 5));
	}

	@Test
	void carriesTheVariantOfAnAssign() {
		var assign = new Assign(GAME, Color.WHITE, "sf", "bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/BBQNNRKR w KQkq - 0 1",
				new TimeControl(1_000, 0), "x", null, null, null, null, null, null, Variant.CHESS960);

		String written = json.writeValueAsString(assign);

		assertThat(written).contains("\"variant\":\"chess960\"");
		assertThat(json.readValue(written, Message.class)).isEqualTo(assign);
		assertThat(assign.rules()).isEqualTo(Variant.CHESS960);
		assertThat(new Assign(GAME, Color.WHITE, "sf", Notation.START_FEN, new TimeControl(1_000, 0), "x").rules())
			.isEqualTo(Variant.STANDARD);
	}

	@Test
	void marksTheAssignOfAnEntryThatJoinedByItself() {
		var assign = new Assign(GAME, Color.WHITE, "sf", Notation.START_FEN, new TimeControl(1_000, 0), "x", null, null,
				"Winter cup", "1.1", null, null, null, true);

		String written = json.writeValueAsString(assign);

		assertThat(written).contains("\"autoJoined\":true");
		assertThat(json.readValue(written, Message.class)).isEqualTo(assign);
		assertThat(assign.joinedByItself()).isTrue();
		assertThat(json.writeValueAsString(new Assign(GAME, Color.WHITE, "sf", Notation.START_FEN,
				new TimeControl(1_000, 0), "x"))).doesNotContain("autoJoined");
		assertThat(new Assign(GAME, Color.WHITE, "sf", Notation.START_FEN, new TimeControl(1_000, 0), "x")
			.joinedByItself()).isFalse();
	}

	@Test
	void carriesTheDisplayNameAndFallsBackToIdNameThenKey() {
		var named = new EngineDescription("k7m2q9xd", "Integral v8", null, List.of(), null, null, null,
				"Integral (MultiPV 2)", null);

		String written = json.writeValueAsString(new Engines(List.of(named), LIMITS));

		assertThat(written).contains("\"displayName\":\"Integral (MultiPV 2)\"").doesNotContain("shownName");
		assertThat(named.shownName()).isEqualTo("Integral (MultiPV 2)");
		assertThat(new EngineDescription("sf", "Stockfish 17", null, List.of()).shownName()).isEqualTo("Stockfish 17");
		assertThat(new EngineDescription("sf", " ", null, List.of()).shownName()).isEqualTo("sf");
		assertThat(json.readValue("{\"type\":\"engines\",\"engines\":[{\"name\":\"sf\",\"idName\":\"SF\","
				+ "\"options\":[]}]}", Message.class))
			.isInstanceOfSatisfying(Engines.class, read -> assertThat(read.engines().getFirst().displayName()).isNull());
	}

	@Test
	void carriesHardLimitsFootprintsAndThePick() {
		var engines = new Engines(List.of(new EngineDescription("sf", "Stockfish 17", null, List.of(), 1L, 256L, null,
				null, new Footprint(1, 290)), new EngineDescription("lc0", "Lc0", null, List.of())),
				new Limits(16, 65_536, 25, Limits.AutoJoinPick.ROUND_ROBIN));

		String written = json.writeValueAsString(engines);

		assertThat(written).contains("\"footprint\":{\"threads\":1,\"memoryMb\":290}",
				"\"limits\":{\"threads\":16,\"memoryMb\":65536,\"autoJoinPercent\":25,\"autoJoinPick\":\"round-robin\"}")
			.doesNotContain("\"footprint\":null", "parallel", "loaded");
		assertThat(json.readValue(written, Message.class)).isEqualTo(engines);
	}

	@Test
	void readsAMissingPickAsFirstAndIgnoresTheLimitsOfOlderClients() {
		Message engines = json.readValue("{\"type\":\"engines\",\"engines\":[{\"name\":\"sf\",\"idName\":\"SF\","
				+ "\"options\":[],\"parallel\":2}],\"limits\":{\"threads\":8,\"memoryMb\":1024,\"autoJoinPercent\":50,"
				+ "\"loaded\":2,\"busy\":1}}", Message.class);

		assertThat(engines).isInstanceOfSatisfying(Engines.class, read -> {
			assertThat(read.limits().pickOrDefault()).isEqualTo(Limits.AutoJoinPick.FIRST);
			assertThat(read.engines().getFirst().footprint()).isNull();
		});
	}

	@Test
	void computesTheAutoJoinShareRoundedDown() {
		assertThat(new Limits(16, 65_536, 25).autoJoined()).isEqualTo(new Footprint(4, 16_384));
		assertThat(new Limits(3, 1_000, 50).autoJoined()).isEqualTo(new Footprint(1, 500));
		assertThat(new Limits(3, 1_000, 0).autoJoined()).isEqualTo(new Footprint(0, 0));
	}

	@Test
	void checksTheRangeOfLimitsAndFootprints() {
		assertThat(new Limits(16, 65_536, 25).valid()).isTrue();
		assertThat(new Limits(1, 1, 0).valid()).isTrue();
		assertThat(new Limits(1024, Footprint.MAX_MEMORY_MB, 100).valid()).isTrue();
		assertThat(new Limits(0, 1, 0).valid()).isFalse();
		assertThat(new Limits(1025, 1, 0).valid()).isFalse();
		assertThat(new Limits(1, 0, 0).valid()).isFalse();
		assertThat(new Limits(1, Footprint.MAX_MEMORY_MB + 1, 0).valid()).isFalse();
		assertThat(new Limits(1, 1, -1).valid()).isFalse();
		assertThat(new Limits(1, 1, 101).valid()).isFalse();
		assertThat(new Footprint(1, 1).valid()).isTrue();
		assertThat(new Footprint(0, 1).valid()).isFalse();
		assertThat(new Footprint(1, 0).valid()).isFalse();
	}

	@Test
	void ignoresUnknownFields() {
		Message message = json.readValue("{\"type\":\"ping\",\"nonce\":3,\"later\":true}", Message.class);

		assertThat(message).isEqualTo(new Ping(3));
	}

	@Test
	void rejectsAnUnknownType() {
		assertThatThrownBy(() -> json.readValue("{\"type\":\"resign\",\"gameId\":\"" + GAME + "\"}", Message.class))
			.isInstanceOf(JacksonException.class);
	}

	@Test
	void hidesTheTokenInLogs() {
		assertThat(new Hello(Version.current(), "x", "laptop", "secret-token-secret-token-secret").toString())
			.doesNotContain("secret");
	}
}
