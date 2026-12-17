package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BoardsControllerTests {

	private static final ParameterizedTypeReference<ServerSentEvent<JsonNode>> EVENT = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	private int port;

	@Autowired
	private GameEvents events;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	private WebTestClient http() {
		return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(Duration.ofSeconds(10))
			.build();
	}

	@Test
	void streamsTheRunningGamesAsBoards() {
		UUID id = UUID.randomUUID();
		GameFixtures.publish(events, new GameEvent.GameStarted(id, GameFixtures.header(id, Instant.now())));
		GameFixtures.publish(events, new GameEvent.PlayStarted(id, Instant.now()));

		StepVerifier.create(http().get()
			.uri("/api/boards/events")
			.accept(MediaType.TEXT_EVENT_STREAM)
			.exchange()
			.expectStatus()
			.isOk()
			.returnResult(EVENT)
			.getResponseBody())
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				JsonNode board = null;
				for (JsonNode candidate : event.data().get("boards")) {
					if (candidate.get("id").asString().equals(id.toString())) {
						board = candidate;
					}
				}
				assertThat(board).isNotNull();
				assertThat(board.get("state").asString()).isEqualTo("playing");
				assertThat(board.get("white").get("displayName").asString()).isEqualTo("one 1.0");
				assertThat(board.get("clocks").get("running").asString()).isEqualTo("white");
			})
			.thenCancel()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void answersNotFoundForATournamentTheViewerMayNotSee() {
		http().get().uri("/api/boards/events?tournament={id}", UUID.randomUUID()).accept(MediaType.TEXT_EVENT_STREAM)
			.exchange().expectStatus().isNotFound();
	}
}
