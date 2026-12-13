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

/** A server in yolo mode (F05): clients sign in with a name alone, as {@code yolo/name}; tokens are refused. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.yolo=true", "bestnode.link.ping-interval=100ms" })
class YoloLinkTests {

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
			assertThat(client.next(Hello.class, WAIT).name()).isEqualTo("yolo/laptop");
			client.next(Ping.class, WAIT);

			twin.send(new Hello(Version.current(), "test", "laptop", null));
			twin.next(Hello.class, WAIT);
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4005);
		}
	}

	@Test
	void refusesTokensAndNamesThatAreBlankOrHaveASlash() {
		try (var withToken = TestClient.connect(uri()); var slashed = TestClient.connect(uri());
				var nameless = TestClient.connect(uri())) {
			withToken.send(new Hello(Version.current(), "test", "one", LinkTests.TOKEN_ONE));
			slashed.send(new Hello(Version.current(), "test", "peter/laptop", null));
			nameless.send(new Hello(Version.current(), "test", " ", null));

			assertThat(withToken.closeStatus(WAIT).getCode()).isEqualTo(4001);
			assertThat(slashed.closeStatus(WAIT).getCode()).isEqualTo(4001);
			assertThat(nameless.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + LinkConfiguration.PATH);
	}
}
