package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ch.fahsel.bestnode.server.support.TestClient.Close;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.link.hello-timeout=500ms", "bestnode.link.ping-interval=100ms", "bestnode.link.max-frame=4KB" })
class LinkTests {

	static final String TOKEN_ONE = "one-one-one-one-one-one-one-one-one";

	static final String TOKEN_TWO = "two-two-two-two-two-two-two-two-two";

	private static final Duration WAIT = Duration.ofSeconds(5);

	@LocalServerPort
	private int port;

	@Autowired
	private PlayerDirectory directory;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	/** The clients tester/one and tester/two with their tokens (F05). */
	@BeforeEach
	void clients(@Autowired DatabaseClient database) {
		TestAccounts.client(database, "tester", "one", TOKEN_ONE);
		TestAccounts.client(database, "tester", "two", TOKEN_TWO);
	}

	@Test
	void signsInAnswersHelloAndPings() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_ONE));

			Hello hello = client.next(Hello.class, WAIT);
			assertThat(hello.protocol()).isEqualTo(Version.current());
			assertThat(hello.token()).isNull();
			assertThat(hello.name()).as("the name it plays under (F05)").isEqualTo("tester/one");
			Ping first = client.next(Ping.class, WAIT);
			client.send(new Pong(first.nonce()));
			assertThat(client.next(Ping.class, WAIT).nonce()).isGreaterThan(first.nonce());
		}
	}

	@Test
	void showsTheReportedEnginesInTheLobbyUntilTheClientLeaves() {
		var client = TestClient.connect(uri());
		client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
		client.next(Hello.class, WAIT);
		client.send(new Engines(List.of(new EngineDescription("fake", "Fake 1.0", "tests", List.of()))));

		Lobby lobby = directory.lobby().filter(l -> l.reported("tester/two")).blockFirst(WAIT);
		assertThat(lobby.player("tester/two", "fake").orElseThrow().engine().idName()).isEqualTo("Fake 1.0");
		assertThat(lobby.player("tester/two", "fake").orElseThrow().label()).isEqualTo("Fake 1.0 (tester/two)");
		assertThat(lobby.limits("tester/two")).as("a client without limits plays one game at a time").contains(new Limits(1, 1));
		assertThat(lobby.players("tester/one")).isEmpty();
		assertThat(lobby.clients()).contains("tester/two");

		client.close();
		assertThat(directory.lobby().filter(l -> !l.connected("tester/two")).blockFirst(WAIT)).isNotNull();
	}

	@Test
	void showsSeveralEnginesOfAClientWithItsLimits() {
		var client = TestClient.connect(uri());
		client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
		client.next(Hello.class, WAIT);
		client.send(new Engines(List.of(new EngineDescription("sf", "Stockfish 17", "tests", List.of()),
				new EngineDescription("lc0", "Lc0 0.32", "tests", List.of())), new Limits(2, 1)));

		Lobby lobby = directory.lobby().filter(l -> l.reported("tester/two")).blockFirst(WAIT);
		assertThat(lobby.players("tester/two")).extracting(player -> player.engine().name()).containsExactly("sf", "lc0");
		assertThat(lobby.limits("tester/two")).contains(new Limits(2, 1));

		client.close();
		assertThat(directory.lobby().filter(l -> !l.connected("tester/two")).blockFirst(WAIT)).isNotNull();
	}

	@Test
	void refusesInvalidEnginesOrLimits() {
		var a = new EngineDescription("a", "A", "tests", List.of());
		var refused = List.of(new Engines(List.of()), new Engines(List.of(a, a)),
				new Engines(java.util.stream.IntStream.range(0, 65)
					.mapToObj(i -> new EngineDescription("e" + i, "E", "tests", List.of()))
					.toList()),
				new Engines(List.of(a), new Limits(0, 1)), new Engines(List.of(a), new Limits(1, 0)),
				new Engines(List.of(a), new Limits(1, 2)), new Engines(List.of(a), new Limits(2, 1, 0)),
				new Engines(List.of(new EngineDescription("p", "P", "tests", List.of(), 0, null, null))),
				new Engines(List.of(new EngineDescription("p", "P", "tests", List.of(), 65, null, null))),
				// auto-join criteria out of range, an unknown variant, a format that is no format name (F21)
				new Engines(List.of(autoJoining(new AutoJoin(null, null, null, null, null, null, null, 0, null)))),
				new Engines(List.of(autoJoining(new AutoJoin(null, 600, 60, null, null, null, null, null, null)))),
				new Engines(List.of(autoJoining(
						new AutoJoin(java.util.Arrays.asList(Variant.STANDARD, null), null, null, null, null, null, null, null,
								null)))),
				new Engines(List.of(autoJoining(
						new AutoJoin(null, null, null, null, null, List.of("Round Robin"), null, null, null)))));
		for (Engines engines : refused) {
			try (var client = TestClient.connect(uri())) {
				client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
				client.next(Hello.class, WAIT);
				client.send(engines);

				assertThat(client.closeStatus(WAIT).getCode()).as(engines.toString()).isEqualTo(4004);
			}
		}
	}

	@Test
	void passesTheAutoJoinCriteriaOnToTheLobby() {
		var criteria = new AutoJoin(List.of(Variant.STANDARD), 30, 600, 4, AutoJoin.Ponder.OFF, List.of("round-robin"), 200,
				2, List.of("peter"));
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
			client.next(Hello.class, WAIT);
			client.send(new Engines(List.of(autoJoining(criteria))));

			Lobby lobby = directory.lobby().filter(l -> l.reported("tester/two")).blockFirst(WAIT);
			assertThat(lobby.players("tester/two")).singleElement()
				.satisfies(player -> assertThat(player.engine().autoJoin()).isEqualTo(criteria));
		}
	}

	private static EngineDescription autoJoining(AutoJoin criteria) {
		return new EngineDescription("a", "A", "tests", List.of(), null, null, null, criteria);
	}

	@Test
	void refusesEngineNamesWithASlash() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
			client.next(Hello.class, WAIT);
			client.send(new Engines(List.of(new EngineDescription("a/b", "Fake", "tests", List.of()))));

			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4004);
		}
	}

	@Test
	void refusesDisplayNamesThatAreTooLongOrReportedTwice() {
		for (List<EngineDescription> engines : List.of(
				List.of(named("a", "x".repeat(41))),
				List.of(named("a", "Stockfish 17"), named("b", "stockfish 17")))) {
			try (var client = TestClient.connect(uri())) {
				client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
				client.next(Hello.class, WAIT);
				client.send(new Engines(engines));

				assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4004);
			}
		}
	}

	private static EngineDescription named(String key, String displayName) {
		return new EngineDescription(key, "Fake", "tests", List.of(), null, null, null, null, displayName);
	}

	@Test
	void refusesEngineNamesWithControlCharacters() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
			client.next(Hello.class, WAIT);
			client.send(new Engines(List.of(new EngineDescription("fake\n", "Fake", "tests", List.of()))));

			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4000);
		}
	}

	@Test
	void refusesAnUnknownToken() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, "x".repeat(40)));

			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
	}

	@Test
	void refusesANameWithoutTokenOutsideYoloMode() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", "laptop", null));

			assertThat(client.closeStatus(WAIT).getReason()).isEqualTo("this server needs a token");
		}
	}

	@Test
	void refusesAnotherMajorVersion() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(new Version(ProtocolVersion.MAJOR + 1, 0), "test", null, TOKEN_ONE));

			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4002);
		}
	}

	@Test
	void refusesAClientWithoutHello() {
		try (var silent = TestClient.connect(uri()); var pong = TestClient.connect(uri());
				var malformed = TestClient.connect(uri())) {
			pong.send(new Pong(1));
			malformed.sendRaw("{\"type\":\"resign\"}");

			Close silentClose = silent.closeStatus(WAIT);
			assertThat(silentClose.getCode()).as(silentClose.toString()).isEqualTo(4000);
			assertThat(pong.closeStatus(WAIT).getReason()).isEqualTo("the first message must be hello");
			Close malformedClose = malformed.closeStatus(WAIT);
			assertThat(malformedClose.getCode()).as(malformedClose.toString()).isEqualTo(4000);
		}
	}

	@Test
	void aNewConnectionOfTheSameClientReplacesTheFormerOne() {
		try (var first = TestClient.connect(uri()); var second = TestClient.connect(uri())) {
			first.send(new Hello(Version.current(), "test", null, TOKEN_ONE));
			first.next(Hello.class, WAIT);
			second.send(new Hello(Version.current(), "test", null, TOKEN_ONE));

			second.next(Hello.class, WAIT);
			assertThat(first.closeStatus(WAIT).getCode()).isEqualTo(4005);
			second.next(Ping.class, WAIT);
		}
	}

	@Test
	void ignoresMessagesForSeatsTheClientDoesNotHoldButClosesOnMalformedOnes() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_ONE));
			client.next(Hello.class, WAIT);
			client.send(new BestMove(UUID.randomUUID(), Color.WHITE, "e2e4", 0));
			client.next(Ping.class, WAIT);
			client.next(Ping.class, WAIT);

			client.sendRaw("not json");
			Close close = client.closeStatus(WAIT);
			assertThat(close.getCode()).as(close.toString()).isEqualTo(4000);
		}
	}

	@Test
	void closesOnAFrameOverTheLimit() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_ONE));
			client.next(Hello.class, WAIT);

			client.sendRaw("{\"type\":\"pong\",\"nonce\":1,\"padding\":\"" + "x".repeat(5_000) + "\"}");

			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(1009);
		}
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + LinkConfiguration.PATH);
	}
}
