package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import tools.jackson.databind.JsonNode;

/** What a tab follows, over HTTP (ADR 0025). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FollowControllerTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void keepsAFollowOfAVisibleTournamentAndRefusesTheRest() {
		WebTestClient alice = TestAccounts.http(port, database, "alice");
		WebTestClient guest = TestAccounts.http(port, database, null);
		String open = create(alice, "Open cup", "public");
		String closed = create(alice, "Closed cup", "participants");
		String viewer = "/api/follows/" + UUID.randomUUID();

		alice.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "engine:alice/c1/sf")).exchange()
			.expectStatus().isNoContent();
		guest.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "next")).exchange()
			.expectStatus().isNoContent();
		alice.delete().uri(viewer).exchange().expectStatus().isNoContent();
		alice.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "strongest")).exchange()
			.expectStatus().isNoContent();
		guest.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "site:standard")).exchange()
			.expectStatus().isNoContent();
		alice.put().uri(viewer).bodyValue(Map.of("target", "site:chess960")).exchange().expectStatus().isNoContent();
		alice.put().uri(viewer).bodyValue(Map.of("target", "site:dfrc")).exchange().expectStatus().isBadRequest();
		alice.put().uri(viewer).bodyValue(Map.of("target", "strongest")).exchange().expectStatus().isBadRequest();

		alice.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "elsewhere")).exchange()
			.expectStatus().isBadRequest();
		alice.put().uri(viewer).bodyValue(Map.of("target", "next")).exchange().expectStatus().isBadRequest();
		guest.put().uri(viewer).bodyValue(Map.of("tournament", closed, "target", "next")).exchange()
			.expectStatus().isNotFound();
		alice.put().uri(viewer).bodyValue(Map.of("tournament", UUID.randomUUID().toString(), "target", "next")).exchange()
			.expectStatus().isNotFound();
		alice.put().uri("/api/follows/not-a-uuid").bodyValue(Map.of("tournament", open, "target", "next")).exchange()
			.expectStatus().isBadRequest();
		WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
			.put().uri(viewer).bodyValue(Map.of("tournament", open, "target", "next")).exchange()
			.expectStatus().isForbidden();
	}

	@Test
	void theStrongestGamesOfTheSiteComeAsAStreamOfAVariantWithARanking() {
		WebTestClient guest = TestAccounts.http(port, database, null);

		List<String> first = guest.get().uri("/api/live/strongest?variant=standard&viewer=" + UUID.randomUUID())
			.accept(MediaType.TEXT_EVENT_STREAM)
			.exchange()
			.expectStatus().isOk()
			.returnResult(String.class)
			.getResponseBody()
			.take(1)
			.collectList()
			.block(Duration.ofSeconds(10));
		assertThat(first).containsExactly("{\"games\":[]}");
		guest.get().uri("/api/live/strongest?variant=dfrc").accept(MediaType.TEXT_EVENT_STREAM).exchange()
			.expectStatus().isBadRequest();
	}

	private static String create(WebTestClient http, String name, String visibility) {
		return http.post().uri("/api/tournaments").bodyValue(Map.of("name", name, "visibility", visibility)).exchange()
			.expectStatus().is2xxSuccessful()
			.expectBody(JsonNode.class)
			.returnResult()
			.getResponseBody()
			.get("id")
			.asString();
	}
}
