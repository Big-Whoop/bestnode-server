package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

	static Stream<Message> everyType() {
		return Stream.of(new Hello(Version.current(), "bestnode-client 0.1.0", "laptop", "t".repeat(32)),
				new Hello(Version.current(), "bestnode-server 0.1.0", null, null),
				new Engines(List.of(new EngineDescription("stockfish", "Stockfish 17", "the Stockfish developers",
						List.of(new UciOption.Check("Ponder", false), new UciOption.Spin("Hash", 16, 1, 33554432),
								new UciOption.Combo("Style", "Normal", List.of("Solid", "Normal", "Risky")),
								new UciOption.Button("Clear Hash"), new UciOption.Text("Debug Log File", ""))))),
				new Assign(GAME, Color.WHITE, "stockfish", Notation.START_FEN, new TimeControl(60_000, 1_000),
						"stockfish (other-box)"),
				new Ready(GAME, Color.BLACK), new Go(GAME, Color.BLACK, List.of("e2e4"), 59_000, 60_000, 1_000, 1_000),
				new Info(GAME, Color.BLACK, 1, 1, 20, 28, new Score(-31, null, Score.Bound.LOWER), 1_000_000L,
						900_000L, 1_100L, List.of("e7e5", "g1f3")),
				new Info(GAME, Color.WHITE, 2, null, null, null, new Score(null, 3, null), null, null, null, null),
				new BestMove(GAME, Color.BLACK, "e7e5", 1_234), new Stop(GAME, Color.WHITE),
				new End(GAME, Color.WHITE, Result.DRAW, Termination.TIME_FORFEIT, "white's flag fell"),
				new End(GAME, Color.BLACK, null, null, "engine exited"), new Ping(7), new Pong(7));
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
		assertThat(json.writeValueAsString(new UciOption.Spin("Hash", 16, 1, 1024)))
			.isEqualTo("{\"type\":\"spin\",\"name\":\"Hash\",\"default\":16,\"min\":1,\"max\":1024}");
		assertThat(json.writeValueAsString(new Hello(Version.current(), "x", null, null))).doesNotContain("token");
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
