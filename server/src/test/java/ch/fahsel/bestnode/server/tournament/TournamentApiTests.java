package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.support.TestAccounts;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.beans.factory.annotation.Autowired;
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
		properties = {
				"bestnode.link.ping-interval=200ms", "bestnode.site-name=BestNode tests" })
class TournamentApiTests {

	static final String TOKEN = "tournament-tournament-tournament-";

	private static final Duration WAIT = Duration.ofSeconds(10);

	@LocalServerPort
	private int port;

	@TempDir
	Path directory;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	/** alice/c1, bob/c2 and carol/c3 with their tokens (F05). */
	@BeforeEach
	void clients() {
		TestAccounts.client(database, "alice", "c1", TOKEN + "1");
		TestAccounts.client(database, "bob", "c2", TOKEN + "2");
		TestAccounts.client(database, "carol", "c3", TOKEN + "3");
	}

	@Test
	void playsARoundRobinOfFourToTheEndAndShowsItLive() throws Exception {
		WebTestClient http = TestAccounts.http(port, database, "alice");
		WebTestClient bob = TestAccounts.http(port, database, "bob");
		WebTestClient carol = TestAccounts.http(port, database, "carol");
		WebTestClient guest = TestAccounts.http(port, database, null);
		List<TestClient> clients = new ArrayList<>();
		// alice/c1 brings two engines with room for two games; bob/c2 and carol/c3 one engine with room for one game.
		var twoEngines = new PlayingClient(List.of("engine1", "engine4"), Fakes.limits(2, 2), 1);
		try {
			for (int i = 1; i <= 3; i++) {
				TestClient client = TestClient.connect(uri(), i == 1 ? twoEngines : new PlayingClient("engine" + i, i));
				client.send(PlayingClient.hello(TOKEN + i));
				clients.add(client);
			}
			awaitConnected(http);
			awaitConnected(bob);
			awaitConnected(carol);
			http.get().uri("/api/clients").exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.length()").isEqualTo(1)
				.jsonPath("$[0].name").isEqualTo("alice/c1")
				.jsonPath("$[0].limits.threads").isEqualTo(2)
				.jsonPath("$[0].limits.memoryMb").isEqualTo(200)
				.jsonPath("$[0].engines[0].footprint.threads").isEqualTo(1)
				.jsonPath("$[0].engines[1].name").isEqualTo("engine4")
				.jsonPath("$[0].engines[1].idName").isEqualTo("engine4 1.0");
			bob.get().uri("/api/clients").exchange().expectStatus().isOk().expectBody()
				.jsonPath("$[0].name").isEqualTo("bob/c2")
				.jsonPath("$[0].limits.threads").isEqualTo(1);

			guest.post().uri("/api/tournaments").bodyValue(Map.of("name", "Guest cup")).exchange()
				.expectStatus().isUnauthorized();
			WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
				.post().uri("/api/tournaments").bodyValue(Map.of("name", "No CSRF")).exchange()
				.expectStatus().isForbidden();
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("name");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Modes", "roundMode", "whenever")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("roundMode");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Cup", "format", "knockout")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("format");
			// a Swiss (F36): its defaults, and the fields it refuses
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Swiss", "format", "swiss")).exchange()
				.expectStatus().isCreated().expectBody()
				.jsonPath("$.settings.seeding").isEqualTo("ranking")
				.jsonPath("$.settings.roundMode").isEqualTo("round-by-round")
				.jsonPath("$.settings.swiss").exists()
				.jsonPath("$.settings.tiebreaks[0]").isEqualTo("buchholz-cut-1");
			http.post().uri("/api/tournaments")
				.bodyValue(Map.of("name", "Swiss", "format", "swiss", "roundMode", "available-opponents")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("roundMode");
			http.post().uri("/api/tournaments")
				.bodyValue(Map.of("name", "Swiss", "format", "swiss", "swiss", Map.of("rounds", 31))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("swiss.rounds");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Triples", "gamesPerEncounter", 3)).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("gamesPerEncounter");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Forever", "cycles", 101)).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("cycles");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Lots", "tiebreaks", List.of("lots"))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("tiebreaks");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Twice", "tiebreaks", List.of("wins", "wins")))
				.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("tiebreaks");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Brave", "tiebreaks", List.of("wins", "buchholz")))
				.exchange().expectStatus().isCreated().expectBody()
				.jsonPath("$.settings.tiebreaks[0]").isEqualTo("wins")
				.jsonPath("$.settings.tiebreaks[1]").isEqualTo("buchholz")
				.jsonPath("$.standings.tiebreaks[0].label").isEqualTo("W");
			String brave = (String) http.post().uri("/api/tournaments")
				.bodyValue(Map.of("name", "Braver", "tiebreaks", List.of("wins", "buchholz"))).exchange()
				.expectStatus().isCreated().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				}).returnResult().getResponseBody().get("id");
			// the form does not send tiebreaks: an edit without them keeps the chosen ones
			http.put().uri("/api/tournaments/{id}", brave).bodyValue(Map.of("name", "Braver", "initialMs", 30_000))
				.exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.settings.tiebreaks[0]").isEqualTo("wins")
				.jsonPath("$.settings.tiebreaks[1]").isEqualTo("buchholz");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Classic")).exchange()
				.expectStatus().isCreated().expectBody()
				.jsonPath("$.settings.tiebreaks[0]").isEqualTo("sonneborn-berger")
				.jsonPath("$.settings.tiebreaks[2]").isEqualTo("wins");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Old client", "format", "double-round-robin"))
				.exchange().expectStatus().isCreated().expectBody()
				.jsonPath("$.settings.format").isEqualTo("round-robin")
				.jsonPath("$.settings.gamesPerEncounter").isEqualTo(2)
				.jsonPath("$.settings.cycles").isEqualTo(1);
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Variants", "variant", "crazyhouse")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("variant");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Fischer", "variant", "chess960",
					"chess960Positions", List.of(1000))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("chess960Positions");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Short draws", "adjudication",
					Map.of("draw", Map.of("fromMove", 34, "moves", 0, "withinCp", 20, "quietOnly", false)))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("adjudication.draw.moves");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Vague draws", "adjudication",
					Map.of("draw", Map.of("fromMove", 34, "moves", 8)))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("adjudication.draw.withinCp");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Long games", "adjudication",
					Map.of("maxMoves", 5))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("adjudication.maxMoves");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Endgames", "adjudication",
					Map.of("tablebase", Map.of("maxPieces", 9)))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("adjudication.tablebase.maxPieces");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Endgames", "adjudication",
					Map.of("tablebase", Map.of("maxPieces", 5)))).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("adjudication.tablebase.maxPieces")
				.jsonPath("$.reason").isEqualTo("this server has no tablebases");
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Fishtest rules", "adjudication",
					Map.of("draw", Map.of("fromMove", 34, "moves", 8, "withinCp", 20, "quietOnly", false), "win",
							Map.of("moves", 3, "atLeastCp", 600, "bothAgree", false)))).exchange()
				.expectStatus().isCreated().expectBody()
				.jsonPath("$.settings.adjudication.draw.fromMove").isEqualTo(34)
				.jsonPath("$.settings.adjudication.win.atLeastCp").isEqualTo(600)
				.jsonPath("$.settings.adjudication.maxMoves").doesNotExist();
			http.post().uri("/api/tournaments").bodyValue(Map.of("name", "Ghosts", "slots", List.of(Map.of("user", "nobody"))))
				.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("slots");
			Map<String, Object> created = http.post()
				.uri("/api/tournaments")
				.bodyValue(Map.of("name", "API cup", "initialMs", 30_000, "incrementMs", 0, "openSlots", 2))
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
			assertThat(((Map<?, ?>) created.get("settings")).get("visibility")).as("the default (F05)").isEqualTo("public");
			assertThat(((Map<?, ?>) created.get("settings")).get("variant")).as("the default (F14)").isEqualTo("standard");
			assertThat(created.get("owner")).isEqualTo("alice");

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
			// the owner's two engines are entries at once
			http.put().uri("/api/tournaments/{id}", id)
				// alice's two engines on one client play too (F41)
				.bodyValue(Map.of("name", "API cup", "initialMs", 30_000, "incrementMs", 0, "openSlots", 2, "slots",
						List.of(Map.of("engine", Map.of("client", "alice/c1", "engine", "engine1")),
								Map.of("engine", Map.of("client", "alice/c1", "engine", "engine4"))),
						"engineJoin", List.of("same-client", "other-users")))
				.exchange().expectStatus().isOk().expectBody().jsonPath("$.entries.length()").isEqualTo(2);
			bob.put().uri("/api/tournaments/{id}", id).bodyValue(Map.of("name", "Bob's cup")).exchange()
				.expectStatus().isForbidden();
			bob.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "alice/c1", "engine", "engine1"))
				.exchange().expectStatus().isForbidden();
			bob.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "bob/c2", "engine", "komodo"))
				.exchange().expectStatus().isEqualTo(422);
			bob.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "bob/c2")).exchange()
				.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("engine");
			bob.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "bob/c2", "engine", "engine2"))
				.exchange().expectStatus().isOk();
			carol.post().uri("/api/tournaments/{id}/entries", id)
				.bodyValue(Map.of("slot", "open", "client", "carol/c3", "engine", "engine3")).exchange().expectStatus().isOk();
			bob.delete().uri("/api/tournaments/{id}/entries/{user}/{client}/{engine}", id, "carol", "c3", "engine3")
				.exchange().expectStatus().isForbidden();
			carol.delete().uri("/api/tournaments/{id}/entries/{user}/{client}/{engine}", id, "carol", "c3", "engine3")
				.exchange().expectStatus().isOk();
			carol.delete().uri("/api/tournaments/{id}/entries/{user}/{client}/{engine}", id, "carol", "c3", "engine3")
				.exchange().expectStatus().isNotFound();
			carol.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "carol/c3", "engine", "engine3"))
				.exchange().expectStatus().isOk();
			bob.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isForbidden();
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
				.equals(Set.of("alice/c1/engine1", "alice/c1/engine4")));
			assertThat(twoEngines.mostGamesAtOnce()).as("c1 plays at most two games at once").isBetween(1, 2);

			List<String> types = events.stream().map(ServerSentEvent::event).toList();
			assertThat(types.getFirst()).isEqualTo("snapshot");
			assertThat(types).containsSubsequence("entry", "status", "pairing", "gameStarted", "result", "standings",
					"status");
			assertThat(types.stream().filter("result"::equals)).hasSize(6);
			// F18: ratings and the summary travel with the standings, in the view and on the stream.
			@SuppressWarnings("unchecked")
			Map<String, Object> finishedStandings = (Map<String, Object>) finished.get("standings");
			@SuppressWarnings("unchecked")
			Map<String, Object> summary = (Map<String, Object>) finishedStandings.get("summary");
			assertThat(summary.get("games")).isEqualTo(6);
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> rows = (List<Map<String, Object>>) finishedStandings.get("standings");
			assertThat(rows).allSatisfy(row -> assertThat(row).containsKeys("elo", "eloError", "losNext"));
			assertThat(rows).allSatisfy(row -> assertThat(row.get("elo")).isNotNull());
			assertThat(rows.getLast().get("losNext")).isNull();
			assertThat(events.stream().filter(event -> "standings".equals(event.event())).toList().getLast().data())
				.contains("\"summary\"").contains("\"elo\"").contains("\"eloError\"").contains("\"losNext\"");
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

			// only an admin deletes a tournament that has started, with its games
			http.delete().uri("/api/tournaments/{id}", id).exchange().expectStatus().isEqualTo(409);
			TestAccounts.user(database, "root");
			database.sql("update app_user set admin = true where username = 'root'").then().block(WAIT);
			WebTestClient admin = TestAccounts.http(port, database, "root");
			admin.delete().uri("/api/tournaments/{id}", id).exchange().expectStatus().isNoContent();
			http.get().uri("/api/tournaments/{id}", id).exchange().expectStatus().isNotFound();
			http.get().uri("/api/games?status=finished&size=100&tournament={id}", id).exchange().expectStatus().isOk()
				.expectBody().jsonPath("$.length()").isEqualTo(0);
			assertThat(database.sql("select count(*) as n from game where tournament_id = :id").bind("id", id)
				.map(row -> row.get("n", Long.class)).one().block(WAIT)).isZero();
		}
		finally {
			clients.forEach(TestClient::close);
		}
	}

	private static void awaitConnected(WebTestClient http) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			List<Map<String, Object>> clients = http.get()
				.uri("/api/clients")
				.exchange()
				.expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {
				})
				.returnResult()
				.getResponseBody();
			if (clients != null && clients.stream().filter(client -> !((List<?>) client.get("engines")).isEmpty()).count() == 1) {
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
