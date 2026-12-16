package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameFixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.test.StepVerifier;

/** A game asked for a moment before it starts: a page following into it opens it that early. */
class LiveGamesTests {

	private static final Duration WAIT = Duration.ofSeconds(5);

	private final GameEvents events = new GameEvents();

	private final LiveGames games = new LiveGames(events, new LiveProperties(Duration.ofSeconds(30), 16, Duration.ofMinutes(1)));

	private final Disposable live = games.follow().subscribe();

	@AfterEach
	void stop() {
		live.dispose();
	}

	@Test
	void findsAGameThatStartsWhileItIsWaitedFor() {
		UUID id = UUID.randomUUID();
		StepVerifier.withVirtualTime(() -> games.started(id, WAIT))
			.thenAwait(Duration.ofSeconds(2))
			.then(() -> start(id))
			.thenAwait(LiveGames.START_POLL)
			.assertNext(game -> assertThat(game.view().header().id()).isEqualTo(id))
			.expectComplete()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void findsARunningGameAtOnce() {
		UUID id = UUID.randomUUID();
		start(id);
		StepVerifier.withVirtualTime(() -> games.started(id, WAIT))
			.assertNext(game -> assertThat(game.view().header().id()).isEqualTo(id))
			.expectComplete()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void givesUpOnAGameThatDoesNotStartInTime() {
		StepVerifier.withVirtualTime(() -> games.started(UUID.randomUUID(), WAIT))
			.expectSubscription()
			.expectNoEvent(WAIT.minusMillis(1))
			.thenAwait(Duration.ofMillis(1))
			.expectComplete()
			.verify(Duration.ofSeconds(10));
	}

	private void start(UUID id) {
		GameFixtures.publish(events, new GameEvent.GameStarted(id, GameFixtures.header(id, Instant.now())));
	}
}
