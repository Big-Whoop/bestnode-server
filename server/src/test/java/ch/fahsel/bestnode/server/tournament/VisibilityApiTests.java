package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * A {@code participants} tournament is missing from lists and unknown on its page, PGN, REST and SSE for everyone but
 * its owner, admins and participants (F05).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "bestnode.account.admins=boss@example.org")
class VisibilityApiTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void aParticipantsTournamentIsUnknownToOthers() {
		TestAccounts.user(database, "invitee");
		TestAccounts.user(database, "boss");
		database.sql("update app_user set email = 'boss@example.org' where username = 'boss'").then().block();
		WebTestClient owner = TestAccounts.http(port, database, "hider");
		String name = "Hidden " + UUID.randomUUID();
		Map<String, Object> created = owner.post().uri("/api/tournaments")
			.bodyValue(Map.of("name", name, "visibility", "participants", "slots", List.of(Map.of("user", "invitee"))))
			.exchange().expectStatus().isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		String id = (String) created.get("id");

		for (WebTestClient stranger : List.of(TestAccounts.http(port, database, "stranger"),
				TestAccounts.http(port, database, null))) {
			stranger.get().uri("/api/tournaments/{id}", id).exchange().expectStatus().isNotFound();
			stranger.get().uri("/api/tournaments/{id}/pgn", id).exchange().expectStatus().isNotFound();
			stranger.get().uri("/api/tournaments/{id}/events", id).exchange().expectStatus().isNotFound();
			stranger.get().uri("/api/tournaments/{id}/requests", id).exchange().expectStatus().isNotFound();
			stranger.get().uri("/api/games?tournament={id}", id).exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.length()").isEqualTo(0);
			stranger.get().uri("/api/tournaments").exchange().expectStatus().isOk().expectBody()
				.jsonPath("$[?(@.settings.name == '" + name + "')]").doesNotExist();
			stranger.get().uri("/api/tournaments/page?status=registering&size=100").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.tournaments[?(@.settings.name == '" + name + "')]").doesNotExist();
		}
		for (String allowed : List.of("hider", "invitee", "boss")) {
			WebTestClient http = TestAccounts.http(port, database, allowed);
			http.get().uri("/api/tournaments/{id}", id).exchange().expectStatus().isOk();
			http.get().uri("/api/tournaments/{id}/pgn", id).exchange().expectStatus().isOk();
			http.get().uri("/api/tournaments").exchange().expectStatus().isOk().expectBody()
				.jsonPath("$[?(@.settings.name == '" + name + "')]").exists();
			http.get().uri("/api/tournaments/page?status=registering&size=100").exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.tournaments[?(@.settings.name == '" + name + "')]").exists();
		}
		TestAccounts.http(port, database, "invitee").get().uri("/api/tournaments").exchange().expectBody()
			.jsonPath("$[?(@.settings.name == '" + name + "')].invited").isEqualTo(List.of(true));
		WebTestClient http = TestAccounts.http(port, database, "hider");
		http.get().uri("/api/tournaments/page?status=paused").exchange().expectStatus().isBadRequest();
		http.get().uri("/api/tournaments/page?status=finished&size=101").exchange().expectStatus().isBadRequest();
		http.get().uri("/api/tournaments/page?status=finished&page=-1").exchange().expectStatus().isBadRequest();
	}
}
