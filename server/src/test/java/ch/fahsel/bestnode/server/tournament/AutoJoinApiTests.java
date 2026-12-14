package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.PlayingClient;
import ch.fahsel.bestnode.server.support.TestAccounts;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
 * Two clients whose engines join by themselves (F21) over real WebSockets: a tournament with two open slots shows them
 * as candidates, takes them at the start and plays its game to the end.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.link.ping-interval=200ms", "bestnode.site-name=BestNode tests" })
class AutoJoinApiTests {

	private static final String TOKEN = "auto-join-auto-join-auto-join-auto-";

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@BeforeEach
	void clients() {
		TestAccounts.client(database, "dora", "box", TOKEN + "1");
		TestAccounts.client(database, "emil", "box", TOKEN + "2");
		TestAccounts.client(database, "olga", "box", TOKEN + "3");
	}

	@Test
	void enginesThatJoinByThemselvesPlayAnOpenTournament() throws Exception {
		WebTestClient olga = TestAccounts.http(port, database, "olga");
		var blitz = new AutoJoin(null, 10, 600, null, AutoJoin.Ponder.ANY, List.of("round-robin", "double-round-robin"),
				null, null);
		List<TestClient> clients = new ArrayList<>();
		try {
			clients.add(TestClient.connect(uri(), new PlayingClient(List.of("sf"), PlayingClient.ONE_GAME, 1, blitz)));
			clients.add(TestClient.connect(uri(), new PlayingClient(List.of("sf"), PlayingClient.ONE_GAME, 2, blitz)));
			clients.getFirst().send(PlayingClient.hello(TOKEN + "1"));
			clients.getLast().send(PlayingClient.hello(TOKEN + "2"));

			Map<String, Object> created = olga.post()
				.uri("/api/tournaments")
				.bodyValue(Map.of("name", "Open blitz", "initialMs", 20_000, "incrementMs", 0, "openSlots", 2))
				.exchange()
				.expectStatus()
				.isCreated()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				})
				.returnResult()
				.getResponseBody();
			UUID id = UUID.fromString((String) created.get("id"));
			assertThat(created).extractingByKey("settings").asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
				.containsEntry("autoJoin", true);
			Map<String, Object> registering = await(olga, id, tournament -> ((List<?>) tournament.get("autoJoinCandidates")).size() == 2);
			assertThat((List<?>) registering.get("autoJoinCandidates")).hasSize(2);

			olga.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isOk()
				.expectBody()
				.jsonPath("$.entries.length()").isEqualTo(2)
				.jsonPath("$.entries[0].auto").isEqualTo(true)
				.jsonPath("$.entries[1].auto").isEqualTo(true)
				.jsonPath("$.autoJoinCandidates.length()").isEqualTo(0);

			Map<String, Object> finished = await(olga, id, tournament -> "finished".equals(tournament.get("status")));
			assertThat((List<?>) finished.get("games")).hasSize(1);
		}
		finally {
			clients.forEach(TestClient::close);
		}
	}

	@Test
	void aFillerIsStoredOffersNoSlotAndEntersAtTheStart() throws Exception {
		WebTestClient olga = TestAccounts.http(port, database, "olga");
		WebTestClient dora = TestAccounts.http(port, database, "dora");
		List<TestClient> clients = new ArrayList<>();
		try {
			clients.add(TestClient.connect(uri(),
					new PlayingClient(List.of("sf", "lc0"), PlayingClient.limits(2, 2), 3, null)));
			clients.getFirst().send(PlayingClient.hello(TOKEN + "1"));
			UUID id = UUID.fromString((String) olga.post()
				.uri("/api/tournaments")
				.bodyValue(Map.of("name", "Fillers", "initialMs", 20_000, "incrementMs", 0, "openSlots", 3, "autoJoin", false))
				.exchange()
				.expectStatus()
				.isCreated()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				})
				.returnResult()
				.getResponseBody()
				.get("id"));
			await(dora, id, tournament -> true);
			awaitOk(() -> dora.post().uri("/api/tournaments/{id}/entries", id)
				.bodyValue(Map.of("client", "dora/box", "engine", "sf")).exchange());

			dora.post().uri("/api/tournaments/{id}/fillers", id)
				.bodyValue(Map.of("client", "dora/box", "engine", "lc0"))
				.exchange()
				.expectStatus()
				.isOk()
				.expectBody()
				.jsonPath("$.fillers.length()").isEqualTo(1)
				.jsonPath("$.fillers[0].engine").isEqualTo("lc0")
				.jsonPath("$.entries.length()").isEqualTo(1);
			assertThat(fillerRows(id)).isEqualTo(1);
			// another user may neither offer dora's engine nor take her filler back
			olga.post().uri("/api/tournaments/{id}/fillers", id)
				.bodyValue(Map.of("client", "dora/box", "engine", "lc0"))
				.exchange()
				.expectStatus()
				.isForbidden();

			olga.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isOk()
				.expectBody()
				.jsonPath("$.entries.length()").isEqualTo(2)
				.jsonPath("$.entries[1].engine").isEqualTo("lc0")
				.jsonPath("$.entries[1].auto").isEqualTo(false)
				.jsonPath("$.fillers.length()").isEqualTo(0);
			assertThat(fillerRows(id)).isZero();
		}
		finally {
			clients.forEach(TestClient::close);
		}
	}

	private long fillerRows(UUID id) {
		return database.sql("select count(*) as n from tournament_filler where tournament_id = :id")
			.bind("id", id)
			.map(row -> row.get("n", Long.class))
			.one()
			.block();
	}

	/** Repeats a request until the client's engines have arrived and it succeeds. */
	private static void awaitOk(java.util.function.Supplier<WebTestClient.ResponseSpec> request) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			if (request.get().returnResult(String.class).getStatus().is2xxSuccessful()) {
				return;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the request did not succeed");
	}

	private static Map<String, Object> await(WebTestClient http, UUID id,
			java.util.function.Predicate<Map<String, Object>> until) throws InterruptedException {
		for (int attempt = 0; attempt < 1200; attempt++) {
			Map<String, Object> tournament = http.get()
				.uri("/api/tournaments/{id}", id)
				.exchange()
				.expectStatus()
				.isOk()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				})
				.returnResult()
				.getResponseBody();
			if (until.test(tournament)) {
				return tournament;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the tournament did not get there");
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + "/ws/client");
	}
}
