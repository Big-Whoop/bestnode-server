package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/** The HTTP API of rotations (F52): who may do what, and what the answers hold. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "bestnode.account.admins=boss@example.org")
class RotationApiTests {

	/** Far enough ahead that no tournament opens during the test. */
	private static final String LATER = Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void anAdminMakesChangesPausesAndEndsARotation() {
		WebTestClient admin = TestAccounts.http(port, database, "boss");
		WebTestClient guest = TestAccounts.http(port, database, null);
		String first = series(admin);
		String second = series(admin);
		String name = "Mix " + UUID.randomUUID();

		String id = created(admin, "/api/rotations", body(name, first, true, second, true));
		guest.get().uri("/api/rotations").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[?(@.name == '" + name + "')]").exists();
		guest.get().uri("/api/rotations/{id}", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("active")
			.jsonPath("$.owner").isEqualTo("boss")
			.jsonPath("$.members[0].seriesId").isEqualTo(first)
			.jsonPath("$.members[1].active").isEqualTo(true)
			.jsonPath("$.next").isEqualTo(first)
			.jsonPath("$.passOverMinutes").isEqualTo(10);
		guest.get().uri("/api/series/{id}", first).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("paused")
			.jsonPath("$.rotation.id").isEqualTo(id)
			.jsonPath("$.rotation.name").isEqualTo(name);

		admin.delete().uri("/api/series/{id}/pause", first).exchange().expectStatus().isEqualTo(409);
		admin.post().uri("/api/rotations").bodyValue(body("Other " + name, first, true, second, true)).exchange()
			.expectStatus().isEqualTo(409);
		admin.post().uri("/api/rotations/{id}/next", id).bodyValue(Map.of("seriesId", second)).exchange()
			.expectStatus().isOk().expectBody().jsonPath("$.next").isEqualTo(second);
		admin.put().uri("/api/rotations/{id}", id).bodyValue(body(name, first, true, second, false)).exchange()
			.expectStatus().isOk().expectBody().jsonPath("$.next").isEqualTo(first)
			.jsonPath("$.members[1].active").isEqualTo(false);
		admin.post().uri("/api/rotations/{id}/pause", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("paused");
		admin.post().uri("/api/rotations/{id}/resume", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("active");
		admin.post().uri("/api/rotations/{id}/end", id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("ended")
			.jsonPath("$.members.length()").isEqualTo(0);
		guest.get().uri("/api/series/{id}", first).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.state").isEqualTo("paused")
			.jsonPath("$.rotation").doesNotExist();
	}

	@Test
	void othersMayNotTouchIt() {
		WebTestClient admin = TestAccounts.http(port, database, "boss");
		String first = series(admin);
		String second = series(admin);
		var body = body("Mine " + UUID.randomUUID(), first, true, second, true);
		String id = created(admin, "/api/rotations", body);

		WebTestClient guest = TestAccounts.http(port, database, null);
		guest.post().uri("/api/rotations").bodyValue(body).exchange().expectStatus().isUnauthorized();
		guest.post().uri("/api/rotations/{id}/end", id).exchange().expectStatus().isUnauthorized();
		WebTestClient user = TestAccounts.http(port, database, "turner");
		user.post().uri("/api/rotations").bodyValue(body).exchange().expectStatus().isForbidden();
		user.put().uri("/api/rotations/{id}", id).bodyValue(body).exchange().expectStatus().isForbidden();
		user.post().uri("/api/rotations/{id}/next", id).bodyValue(Map.of("seriesId", second)).exchange().expectStatus()
			.isForbidden();
		user.post().uri("/api/rotations/{id}/pause", id).exchange().expectStatus().isForbidden();
		user.get().uri("/api/rotations/{id}", UUID.randomUUID()).exchange().expectStatus().isNotFound();
	}

	private static Map<String, Object> body(String name, String first, boolean firstActive, String second,
			boolean secondActive) {
		return Map.of("name", name, "members",
				List.of(Map.of("seriesId", first, "active", firstActive),
						Map.of("seriesId", second, "active", secondActive)),
				"firstStart", LATER, "breakMinutes", 0, "passOverMinutes", 10, "opensBeforeMinutes", 5);
	}

	private static String series(WebTestClient admin) {
		return created(admin, "/api/series", Map.of("name", "Forever " + UUID.randomUUID(), "settings",
				Map.of("openSlots", 2), "rule", Map.of("backToBack", true, "firstStart", LATER, "zone", "UTC"),
				"opensBeforeMinutes", 5));
	}

	private static String created(WebTestClient http, String uri, Map<String, Object> body) {
		Map<String, Object> created = http.post().uri(uri).bodyValue(body).exchange().expectStatus().isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		return (String) created.get("id");
	}
}
