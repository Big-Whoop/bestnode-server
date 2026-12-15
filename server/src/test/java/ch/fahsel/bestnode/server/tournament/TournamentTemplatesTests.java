package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The server takes the settings of every template of the tournament form (F40), as the web UI sends them; the
 * frontend tests check that {@code tournament-templates.json} is what the templates give.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TournamentTemplatesTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	// an owner of its own, so that the tournaments left behind are no other test's
	@BeforeEach
	void owner() {
		TestAccounts.client(database, "templates", "c1", "templates-templates-templates-1");
	}

	static Stream<Arguments> templates() throws IOException {
		try (InputStream in = TournamentTemplatesTests.class.getResourceAsStream("/tournament-templates.json")) {
			Map<String, Map<String, Object>> templates = JsonMapper.builder().build().readValue(in,
					new TypeReference<Map<String, Map<String, Object>>>() {
					});
			return templates.entrySet().stream().map(entry -> Arguments.of(entry.getKey(), entry.getValue()));
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("templates")
	void createsATournamentWithTheTemplatesSettings(String key, Map<String, Object> settings) {
		Map<String, Object> request = new HashMap<>(settings);
		request.put("name", "Template " + key);

		Map<String, Object> created = TestAccounts.http(port, database, "templates")
			.post()
			.uri("/api/tournaments")
			.bodyValue(request)
			.exchange()
			.expectStatus()
			.isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			})
			.returnResult()
			.getResponseBody();

		assertThat(created).isNotNull();
		@SuppressWarnings("unchecked")
		Map<String, Object> stored = (Map<String, Object>) created.get("settings");
		for (String field : new String[] { "format", "gamesPerEncounter", "cycles", "roundMode", "initialMs", "incrementMs",
				"variant", "rated", "openSlots", "tiebreaks", "seeding" }) {
			assertThat(stored.get(field)).as(field).isEqualTo(settings.get(field));
		}
		assertThat(stored.get("adjudication")).isEqualTo(settings.get("adjudication"));
	}

}
