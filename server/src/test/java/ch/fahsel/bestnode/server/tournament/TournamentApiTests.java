package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.PlayingClient;
import ch.fahsel.bestnode.server.support.TestClient;
import com.github.bhlangonijr.chesslib.game.Game;
import com.github.bhlangonijr.chesslib.pgn.PgnHolder;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;

/**
 * A round robin of four clients over real WebSockets, created, entered, started and followed over HTTP and
 * SSE, stored in the embedded database.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.clients[0].name=c1", "bestnode.clients[0].token=" + TournamentApiTests.TOKEN + "1",
				"bestnode.clients[1].name=c2", "bestnode.clients[1].token=" + TournamentApiTests.TOKEN + "2",
				"bestnode.clients[2].name=c3", "bestnode.clients[2].token=" + TournamentApiTests.TOKEN + "3",
				"bestnode.clients[3].name=c4", "bestnode.clients[3].token=" + TournamentApiTests.TOKEN + "4",
				"bestnode.link.ping-interval=200ms", "bestnode.site-name=BestNode tests" })
class TournamentApiTests {

	static final String TOKEN = "tournament-tournament-tournament-";

	private static final Duration WAIT = Duration.ofSeconds(10);

	@LocalServerPort
	private int port;

	@TempDir
	Path directory;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void playsARoundRobinOfFourToTheEndAndShowsItLive() throws Exception {
		WebTestClient http = WebTestClient.bindToServer()
			.baseUrl("http://localhost:" + port)
			.responseTimeout(WAIT)
			.build();
		List<TestClient> clients = new ArrayList<>();
		// c1 brings two engines with the default limits (2 loaded, 1 busy); c2 and c3 are clients of protocol 0.4
		// with one engine and no limits.
		var twoEngines = new PlayingClient(List.of("engine1", "engine4"), new Limits(2, 1), 1);
		try {
			for (int i = 1; i <= 3; i++) {
				TestClient client = TestClient.connect(uri(), i == 1 ? twoEngines : new PlayingClient("engine" + i, i));
				client.send(PlayingClient.hello(TOKEN + i));
				clients.add(client);
			}
			awaitConnected(http, 3);
			http.get().uri("/api/clients").exchange().expectStatus().isOk().expectBody()
				.jsonPath("$[0].name").isEqualTo("c1")
				.jsonPath("$[0].limits.loaded").isEqualTo(2)
				.jsonPath("$[0].limits.busy").isEqualTo(1)
				.jsonPath("$[0].engines[1].name").isEqualTo("engine4")
				.jsonPath("$[0].engines[1].idName").isEqualTo("engine4 1.0")
				.jsonPath("$[1].limits.loaded").isEqualTo(1);

			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("name");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Modes", "roundMode", "whenever")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("roundMode");
			Map<String, Object> created = http.post()
				.uri("/api/tournaments")
				.bodyValue(Map.of("name", "API cup", "initialMs", 30_000, "incrementMs", 0))
				.exchange()
				.expectStatus()
				.isCreated()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				})
				.returnResult()
				.getResponseBody();
			UUID id = UUID.fromString((String) created.get("id"));
			assertThat(((Map<?, ?>) created.get("settings")).get("roundMode")).as("the default (F11)")
				.isEqualTo("round-by-round");

			List<ServerSentEvent<String>> events = new CopyOnWriteArrayList<>();
			Disposable stream = WebClient.create("http://localhost:" + port)
				.get()
				.uri("/api/tournaments/{id}/events", id)
				.accept(MediaType.TEXT_EVENT_STREAM)
				.retrieve()
				.bodyToFlux(new ParameterizedTypeReference<ServerSentEvent<String>>() {
				})
				.subscribe(events::add);
			awaitEvents(events, 1);

			http.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isEqualTo(409);
			http.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "nobody", "engine", "x"))
				.exchange().expectStatus().isEqualTo(422);
			http.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "c1", "engine", "komodo"))
				.exchange().expectStatus().isEqualTo(422);
			http.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "c1")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("engine");
			for (String entrant : List.of("c1/engine1", "c2/engine2", "c3/engine3", "c1/engine4")) {
				String[] parts = entrant.split("/");
				http.post().uri("/api/tournaments/{id}/entries", id)
					.bodyValue(Map.of("client", parts[0], "engine", parts[1])).exchange()
					.expectStatus().isOk();
			}
			http.delete().uri("/api/tournaments/{id}/entries/{client}/{engine}", id, "c3", "engine3").exchange()
				.expectStatus().isOk();
			http.delete().uri("/api/tournaments/{id}/entries/{client}/{engine}", id, "c3", "engine3").exchange()
				.expectStatus().isNotFound();
			http.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "c3", "engine", "engine3"))
				.exchange().expectStatus().isOk();
			http.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isOk();
			http.delete().uri("/api/tournaments/{id}", id).exchange().expectStatus().isEqualTo(409);
			http.get().uri("/api/tournaments/{id}", UUID.randomUUID()).exchange().expectStatus().isNotFound();
			http.get().uri("/api/tournaments/{id}/events", UUID.randomUUID()).exchange().expectStatus().isNotFound();

			Map<String, Object> finished = awaitStatus(http, id, "finished");
			stream.dispose();

			@SuppressWarnings("unchecked")
			List<Map<String, Object>> games = (List<Map<String, Object>>) finished.get("games");
			assertThat(games).hasSize(6).allSatisfy(game -> assertThat(game.get("status")).isEqualTo("played"));
			assertThat(games).as("the two engines of c1 meet").anyMatch(game -> Set.of(game.get("white"), game.get("black"))
				.equals(Set.of("c1/engine1", "c1/engine4")));
			assertThat(twoEngines.mostGamesAtOnce()).as("c1 plays one game at a time").isEqualTo(1);

			List<String> types = events.stream().map(ServerSentEvent::event).toList();
			assertThat(types.getFirst()).isEqualTo("snapshot");
			assertThat(types).containsSubsequence("entry", "status", "pairing", "gameStarted", "result", "standings",
					"status");
			assertThat(types.stream().filter("result"::equals)).hasSize(6);
			List<Long> versions = events.stream().map(event -> Long.parseLong(event.id())).toList();
			assertThat(versions).isSorted();

			List<Map<String, Object>> listed = http.get()
				.uri("/api/games?status=finished&size=100&tournament={id}", id)
				.exchange()
				.expectStatus()
				.isOk()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				})
				.returnResult()
				.getResponseBody();
			assertThat(listed).hasSize(6);

			String pgn = http.get()
				.uri("/api/tournaments/{id}/pgn", id)
				.exchange()
				.expectStatus()
				.isOk()
				.expectHeader()
				.contentType("application/x-chess-pgn")
				.expectBody(String.class)
				.returnResult()
				.getResponseBody();
			Path file = Files.createTempFile(directory, "tournament", ".pgn");
			Files.writeString(file, pgn);
			var holder = new PgnHolder(file.toString());
			holder.loadPgn();
			assertThat(holder.getGames()).hasSize(6);
			List<String> rounds = new ArrayList<>();
			for (Game game : holder.getGames()) {
				game.loadMoveText();
				assertThat(game.getHalfMoves()).isNotEmpty();
				assertThat(game.getRound().getEvent().getName()).isEqualTo("API cup");
				rounds.add(game.getRound().getNumber() + "");
			}
			assertThat(pgn).contains("[Round \"1.1.1\"]", "[Round \"3.2.1\"]");
		}
		finally {
			clients.forEach(TestClient::close);
		}
	}

	private static void awaitConnected(WebTestClient http, int count) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			List<Map<String, Object>> clients = http.get()
				.uri("/api/clients")
				.exchange()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				})
				.returnResult()
				.getResponseBody();
			if (clients != null && clients.stream().filter(client -> !((List<?>) client.get("engines")).isEmpty()).count() == count) {
				return;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the clients did not connect");
	}

	private static Map<String, Object> awaitStatus(WebTestClient http, UUID id, String status)
			throws InterruptedException {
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
			if (status.equals(tournament.get("status"))) {
				return tournament;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the tournament did not become " + status);
	}

	private static void awaitEvents(List<?> events, int count) throws InterruptedException {
		for (int attempt = 0; attempt < 100 && events.size() < count; attempt++) {
			Thread.sleep(50);
		}
		assertThat(events).hasSizeGreaterThanOrEqualTo(count);
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + "/ws/client");
	}
}
