package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import org.junit.jupiter.api.Test;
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
class OnlineControllerTests {

	private static final ParameterizedTypeReference<ServerSentEvent<JsonNode>> EVENT = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	private int port;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	private WebTestClient http() {
		return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(Duration.ofSeconds(10))
			.build();
	}

	@Test
	void answersTheOverviewAsItIsNow() {
		http().get()
			.uri("/api/online")
			.exchange()
			.expectStatus()
			.isOk()
			.expectBody()
			.jsonPath("$.clients")
			.isEqualTo(0)
			.jsonPath("$.users")
			.isArray();
	}

	@Test
	void servesThePage() {
		http().get().uri("/online").exchange().expectStatus().isOk();
	}

	@Test
	void streamsASnapshotFirst() {
		StepVerifier.create(http().get()
			.uri("/api/online/events")
			.accept(MediaType.TEXT_EVENT_STREAM)
			.exchange()
			.expectStatus()
			.isOk()
			.returnResult(EVENT)
			.getResponseBody())
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				assertThat(event.data().get("users").isArray()).isTrue();
				assertThat(event.data().get("at")).isNotNull();
			})
			.thenCancel()
			.verify(Duration.ofSeconds(10));
	}
}
