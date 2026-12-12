package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ch.fahsel.bestnode.server.support.TestClient.Close;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.clients[0].name=one", "bestnode.clients[0].token=" + LinkTests.TOKEN_ONE,
				"bestnode.clients[1].name=two", "bestnode.clients[1].token=" + LinkTests.TOKEN_TWO,
				"bestnode.link.hello-timeout=500ms", "bestnode.link.ping-interval=100ms", "bestnode.link.max-frame=4KB" })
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
		EmbeddedDatabase.register(registry);
	}

	@Test
	void signsInAnswersHelloAndPings() {
		try (var client = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", null, TOKEN_ONE));

			Hello hello = client.next(Hello.class, WAIT);
			assertThat(hello.protocol()).isEqualTo(Version.current());
			assertThat(hello.token()).isNull();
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

		Lobby lobby = directory.lobby().filter(l -> l.player("two").isPresent()).blockFirst(WAIT);
		assertThat(lobby.player("two").orElseThrow().engine().idName()).isEqualTo("Fake 1.0");
		assertThat(lobby.player("one")).isEmpty();
		assertThat(lobby.clients()).contains("two");

		client.close();
		assertThat(directory.lobby().filter(l -> !l.connected("two")).blockFirst(WAIT)).isNotNull();
	}

	@Test
	void refusesAClientReportingOtherThanOneEngine() {
		for (List<EngineDescription> engines : List.of(List.<EngineDescription>of(),
				List.of(new EngineDescription("a", "A", "tests", List.of()), new EngineDescription("b", "B", "tests", List.of())))) {
			try (var client = TestClient.connect(uri())) {
				client.send(new Hello(Version.current(), "test", null, TOKEN_TWO));
				client.next(Hello.class, WAIT);
				client.send(new Engines(engines));

				assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4004);
			}
		}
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
	void refusesANameWithoutTokenWhenNotOpen() {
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
	void refusesASecondConnectionOfTheSameClient() {
		try (var first = TestClient.connect(uri()); var second = TestClient.connect(uri())) {
			first.send(new Hello(Version.current(), "test", null, TOKEN_ONE));
			first.next(Hello.class, WAIT);
			second.send(new Hello(Version.current(), "test", null, TOKEN_ONE));

			assertThat(second.closeStatus(WAIT).getCode()).isEqualTo(4003);
			first.next(Ping.class, WAIT);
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
