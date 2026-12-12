package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.GameFixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.http.codec.ServerSentEvent;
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
	void keepsASlowSpectatorToTheNewestAnalysisAndLetsItGoWhenItFallsTooFarBehind() {
		var game = new LiveGame(GameFixtures.header(UUID.randomUUID(), Instant.now()), 4);

		StepVerifier.create(LiveController.withHeartbeat(game.events(), Duration.ofSeconds(30)), 1)
			.expectNextMatches(event -> "snapshot".equals(event.event()))
			.then(() -> {
				for (int i = 0; i < 100; i++) {
					game.apply(LiveGameTests.info(0, Color.WHITE, "e2e4", "e4"));
				}
				for (int ply = 1; ply <= 40; ply++) {
					game.apply(LiveGameTests.move(ply, ply % 2 == 1 ? Color.WHITE : Color.BLACK, "e2e4", "e4"));
				}
			})
			.thenRequest(Long.MAX_VALUE)
			.recordWith(ArrayList::new)
			.thenConsumeWhile(event -> true)
			.consumeRecordedWith(events -> {
				// One per prefetching stage at most, then the newest.
				assertThat(events).filteredOn(event -> "pv".equals(event.event()))
					.hasSizeLessThanOrEqualTo(5)
					.last()
					.extracting(ServerSentEvent::id)
					.isEqualTo("100");
				assertThat(events).filteredOn(event -> "move".equals(event.event()))
					.as("let go long before all 40 moves")
					.hasSizeBetween(1, 19);
			})
			.verifyComplete();
	}

	@Test
	void dropsHeartbeatsAStalledReaderCannotTakeInsteadOfFailing() {
		TestPublisher<LiveEvent> events = TestPublisher.create();

		StepVerifier.withVirtualTime(() -> LiveController.withHeartbeat(events.flux(), Duration.ofSeconds(30)), 0)
			.expectSubscription()
			.thenAwait(Duration.ofHours(2))
			.thenRequest(1)
			.assertNext(event -> assertThat(event.comment()).isEqualTo("heartbeat"))
			.then(events::complete)
			.thenRequest(1)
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
