package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.server.account.ClientRevocations;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Message;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Sinks;

class ClientRegistryTests {

	private static final Duration WAIT = Duration.ofSeconds(5);

	private final ClientRegistry registry = new ClientRegistry(new ClientRevocations());

	@Test
	void aClientThatSignsInWhileTheServerStopsIsClosedWithServiceRestart() {
		registry.start();
		Connection before = connection("a");
		registry.register(before);

		registry.stop();
		Connection after = connection("a");
		registry.register(after);

		assertThat(before.closeRequested().block(WAIT).getCode()).isEqualTo(1012);
		assertThat(after.closeRequested().block(WAIT).getCode()).isEqualTo(1012);
	}

	@Test
	void aNewSignInReplacesTheFormerConnectionWith4005() {
		registry.start();
		Connection former = connection("a");
		registry.register(former);

		registry.register(connection("a"));

		assertThat(former.closeRequested().block(WAIT).getCode()).isEqualTo(4005);
	}

	private Connection connection(String client) {
		return new Connection(client, null, Sinks.many().unicast().<Message>onBackpressureBuffer(), new RoundTrips(5), registry,
				8);
	}
}
