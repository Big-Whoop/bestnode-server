package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** A server with {@code bestnode.link.open}: clients sign in with a name; configured names keep their token. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.link.open=true", "bestnode.clients[0].name=one",
				"bestnode.clients[0].token=" + LinkTests.TOKEN_ONE, "bestnode.link.ping-interval=100ms" })
class OpenLinkTests {

	private static final Duration WAIT = Duration.ofSeconds(5);

	@LocalServerPort
	private int port;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void signsInWithANameAlone() {
		try (var client = TestClient.connect(uri()); var twin = TestClient.connect(uri())) {
			client.send(new Hello(Version.current(), "test", "laptop", null));
			client.next(Hello.class, WAIT);
			client.next(Ping.class, WAIT);

			twin.send(new Hello(Version.current(), "test", "laptop", null));
			twin.next(Hello.class, WAIT);
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4005);
		}
	}

	@Test
	void keepsTokensForConfiguredNames() {
		try (var impostor = TestClient.connect(uri()); var owner = TestClient.connect(uri());
				var nameless = TestClient.connect(uri())) {
			impostor.send(new Hello(Version.current(), "test", "one", null));
			owner.send(new Hello(Version.current(), "test", null, LinkTests.TOKEN_ONE));
			nameless.send(new Hello(Version.current(), "test", " ", null));

			assertThat(impostor.closeStatus(WAIT).getCode()).isEqualTo(4001);
			owner.next(Hello.class, WAIT);
			assertThat(nameless.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + LinkConfiguration.PATH);
	}
}
