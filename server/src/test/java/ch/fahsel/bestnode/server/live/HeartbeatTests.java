package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;
import reactor.test.publisher.TestPublisher;

class HeartbeatTests {

	@Test
	void sendsAHeartbeatCommentAfterTheIntervalAndEndsWithTheEvents() {
		TestPublisher<LiveEvent> events = TestPublisher.create();

		StepVerifier.withVirtualTime(() -> LiveController.withHeartbeat(events.flux(), Duration.ofSeconds(30)))
			.expectSubscription()
			.then(() -> events.next(new LiveEvent(LiveEvent.SNAPSHOT, 0, "snapshot")))
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				assertThat(event.id()).isEqualTo("0");
			})
			.expectNoEvent(Duration.ofSeconds(29))
			.thenAwait(Duration.ofSeconds(1))
			.assertNext(event -> assertThat(event.comment()).isEqualTo("heartbeat"))
			.then(events::complete)
			.verifyComplete();
	}

	@Test
	void aStreamThatEndsAtOnceSendsNoHeartbeat() {
		StepVerifier.withVirtualTime(
				() -> LiveController.withHeartbeat(Flux.just(new LiveEvent(LiveEvent.SNAPSHOT, 0, "x")),
						Duration.ofSeconds(30)))
			.expectNextCount(1)
			.verifyComplete();
	}
}
