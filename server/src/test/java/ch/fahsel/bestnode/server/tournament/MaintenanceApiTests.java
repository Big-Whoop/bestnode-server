package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The API for the machine's updater (F53 §6): only with the configured token, and without one it does not exist. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "bestnode.maintenance.token=" + MaintenanceApiTests.SECRET)
class MaintenanceApiTests {

	static final String SECRET = "0123456789abcdef0123456789abcdef";

	private static final String PATH = "/api/site/maintenance";

	private WebTestClient http;

	@Autowired
	TournamentDirector director;

	@BeforeEach
	void client(@Value("${local.server.port}") int port) {
		http = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
	}

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void refusesAMissingOrWrongToken() {
		http.get().uri(PATH).exchange().expectStatus().isForbidden();
		http.put().uri(PATH).header(MaintenanceController.TOKEN, SECRET + "x")
			.bodyValue(Map.of("until", Instant.now().plusSeconds(600).toString())).exchange()
			.expectStatus().isForbidden();
		http.delete().uri(PATH).header(MaintenanceController.TOKEN, "").exchange().expectStatus().isForbidden();
	}

	@Test
	void holdsAndLiftsWithoutASessionOrACsrfToken() {
		Instant until = Instant.now().plusSeconds(600);
		http.put().uri(PATH).header(MaintenanceController.TOKEN, SECRET).bodyValue(Map.of("until", until.toString()))
			.exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.reached").isEqualTo(true)
			.jsonPath("$.running").isEqualTo(0);
		http.get().uri("/api/site/update").exchange().expectStatus().isOk().expectBody().jsonPath("$.hold.reached")
			.isEqualTo(true);
		http.delete().uri(PATH).header(MaintenanceController.TOKEN, SECRET).exchange().expectStatus().isOk();
		http.get().uri("/api/site/update").exchange().expectStatus().isOk().expectBody().jsonPath("$.hold")
			.doesNotExist();
		http.put().uri(PATH).header(MaintenanceController.TOKEN, SECRET)
			.bodyValue(Map.of("until", Instant.now().plus(Duration.ofHours(3)).toString())).exchange()
			.expectStatus().isBadRequest();
		http.put().uri(PATH).header(MaintenanceController.TOKEN, SECRET).exchange().expectStatus().isBadRequest();
	}

	@Test
	void doesNotExistWithoutATokenAndRefusesAShortOne() {
		var controller = new MaintenanceController(new MaintenanceProperties(" "), director);
		assertThat(controller.state(SECRET).block(Duration.ofSeconds(5)).getStatusCode().value()).isEqualTo(404);
		assertThat(controller.lift(null).block(Duration.ofSeconds(5)).getStatusCode().value()).isEqualTo(404);
		assertThatThrownBy(() -> new MaintenanceProperties("short")).isInstanceOf(IllegalArgumentException.class);
		assertThat(new MaintenanceProperties(SECRET).toString()).doesNotContain(SECRET);
	}
}
