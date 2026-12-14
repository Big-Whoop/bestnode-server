package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.server.account.ClientRevocations;
import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Version;
import java.time.Instant;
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

	@Test
	void aScheduledUpdateIsToldOnlyToClientsThatKnowItAndTheStopForItSaysGoingAway() {
		registry.start();
		Sinks.Many<Message> newSent = Sinks.many().replay().all();
		Sinks.Many<Message> oldSent = Sinks.many().replay().all();
		Connection current = new Connection("new", null, newSent, new RoundTrips(5), registry, 8, Version.current());
		Connection old = new Connection("old", null, oldSent, new RoundTrips(5), registry, 8, new Version(0, 14));
		registry.register(current);
		registry.register(old);
		var update = new Maintenance(Maintenance.Phase.UPDATE, Instant.parse("2026-12-20T02:00:00Z"), "0.10.0",
				Instant.parse("2026-12-20T02:02:00Z"));

		registry.maintenance("new", new Maintenance(Maintenance.Phase.FREE, update.at(), null, update.reconnectAt()));
		registry.maintenance("old", update);
		registry.maintenance("gone", update);
		registry.maintenanceToAll(update);
		registry.goingAway();
		registry.stop();

		newSent.tryEmitComplete();
		oldSent.tryEmitComplete();
		assertThat(newSent.asFlux().collectList().block(WAIT)).extracting(message -> ((Maintenance) message).phase())
			.containsExactly(Maintenance.Phase.FREE, Maintenance.Phase.UPDATE);
		assertThat(oldSent.asFlux().collectList().block(WAIT)).isEmpty();
		assertThat(current.closeRequested().block(WAIT).getCode()).isEqualTo(1001);
		assertThat(old.closeRequested().block(WAIT).getCode()).isEqualTo(1001);
	}

	@Test
	void aClientBackBeforeItsFormerConnectionWasNoticedAsGoneIsToldAgain() {
		registry.start();
		Sinks.Many<Message> firstSent = Sinks.many().replay().all();
		Sinks.Many<Message> againSent = Sinks.many().replay().all();
		registry.register(new Connection("a", null, firstSent, new RoundTrips(5), registry, 8, Version.current()));
		var free = new Maintenance(Maintenance.Phase.FREE, Instant.parse("2026-12-20T02:00:00Z"), null,
				Instant.parse("2026-12-20T02:02:00Z"));
		registry.maintenance("a", free);

		registry.register(new Connection("a", null, againSent, new RoundTrips(5), registry, 8, Version.current()));

		againSent.tryEmitComplete();
		assertThat(againSent.asFlux().collectList().block(WAIT)).containsExactly(free);
	}

	private Connection connection(String client) {
		return new Connection(client, null, Sinks.many().unicast().<Message>onBackpressureBuffer(), new RoundTrips(5), registry,
				8);
	}
}
