package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Yolo mode (F05): no sign-in, registration or mail; every browser is the one admin. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "bestnode.account.yolo=true")
class YoloTests {

	@LocalServerPort
	private int port;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void everyBrowserIsTheAdminWithoutSigningIn() {
		WebTestClient http = WebTestClient.bindToServer()
			.baseUrl("http://localhost:" + port)
			.defaultCookie("XSRF-TOKEN", "yolo")
			.defaultHeader("X-XSRF-TOKEN", "yolo")
			.build();
		http.get().uri("/api/account").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.username").isEqualTo("yolo")
			.jsonPath("$.admin").isEqualTo(true)
			.jsonPath("$.yolo").isEqualTo(true);
		http.get().uri("/api/site").exchange().expectBody().jsonPath("$.yolo").isEqualTo(true)
			.jsonPath("$.registrationOpen").isEqualTo(false);
		http.post().uri("/api/session").bodyValue(Map.of("login", "x", "password", "y")).exchange()
			.expectStatus().isNotFound();
		http.post().uri("/api/account/registration")
			.bodyValue(Map.of("username", "someone", "email", "a@example.org", "password", "Correct-Horse-9")).exchange()
			.expectStatus().isNotFound();

		Map<String, Object> created = http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Yolo cup")).exchange()
			.expectStatus().isCreated().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		http.delete().uri("/api/tournaments/{id}", created.get("id")).exchange().expectStatus().isNoContent();
	}
}
