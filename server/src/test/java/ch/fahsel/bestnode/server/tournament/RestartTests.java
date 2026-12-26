package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Hold;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.BestNodeServerApplication;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.PlayingClient;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

/**
 * The server stops during a tournament game and starts again on the same database (F06): the game is interrupted
 * where it is, the clients are closed with 1012, and after the start the game is continued first as a replacement
 * game from the position before the interrupted half-move.
 */
class RestartTests {

	private static final Duration WAIT = Duration.ofSeconds(15);

	@Test
	void aGameInterruptedByAStopIsContinuedByAReplacementGameAfterTheStart() {
		Map<String, Object> database = new HashMap<>();
		EmbeddedDatabase.register((name, value) -> database.put(name, value.get()));
		String name = "Restart cup " + UUID.randomUUID();
		String afterE4;
		UUID tournament;
		try (ConfigurableApplicationContext first = start(database)) {
			WebTestClient http = http(first);
			// White plays 1. e4, black never answers: the game runs until the server stops.
			try (var one = TestClient.connect(uri(first), stalling("one"));
					var two = TestClient.connect(uri(first), stalling("two"))) {
				one.send(hello("one"));
				two.send(hello("two"));
				one.next(Hello.class, WAIT);
				two.next(Hello.class, WAIT);
				tournament = startedTournament(http, name);
				TestClient black = one.next(Assign.class, WAIT).color() == Color.BLACK ? one : two;
				Go blackToMove = black.next(Go.class, WAIT);
				assertThat(blackToMove.moves()).hasSize(1);
				afterE4 = blackToMove.moves().getFirst();

				first.close();

				assertThat(one.closeStatus(WAIT).getCode()).isEqualTo(1012);
				assertThat(two.closeStatus(WAIT).getCode()).isEqualTo(1012);
			}
		}
		try (ConfigurableApplicationContext second = start(database)) {
			WebTestClient http = http(second);
			Map<String, Object> view = tournament(http, tournament);
			@SuppressWarnings("unchecked")
			Map<String, Object> pairing = ((List<Map<String, Object>>) view.get("games")).getFirst();
			assertThat(pairing.get("status")).isEqualTo("interrupted");
			@SuppressWarnings("unchecked")
			Map<String, Object> resume = (Map<String, Object>) pairing.get("resume");
			assertThat(resume.get("ready")).isEqualTo(true);
			assertThat((String) resume.get("fen")).contains(" b ");
			UUID part = UUID.fromString((String) pairing.get("gameId"));
			http.get().uri("/api/games/{id}", part).exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.moves.length()").isEqualTo(1)
				.jsonPath("$.moves[0].uci").isEqualTo(afterE4)
				.jsonPath("$.end.interrupted").isEqualTo(true);

			try (var one = TestClient.connect(uri(second), new PlayingClient("one", 1));
					var two = TestClient.connect(uri(second), new PlayingClient("two", 2))) {
				one.send(hello("one"));
				two.send(hello("two"));
				Assign assign = one.next(Assign.class, WAIT);
				assertThat(assign.startFen()).isEqualTo(resume.get("fen"));
				assertThat(assign.whiteMs()).isNotNull();
				awaitStatus(http, tournament, "finished");
			}
		}
	}

	/**
	 * F24: a game held by a pause after current moves stays the same game across a restart. The clients are told to
	 * hold and get no end; after the start the game is assigned again under its id, waits while the pause lasts,
	 * and goes on from where it stood once the pause is lifted.
	 */
	@Test
	void aGameHeldByAPauseStaysTheSameGameAcrossARestart() {
		Map<String, Object> database = new HashMap<>();
		EmbeddedDatabase.register((name, value) -> database.put(name, value.get()));
		String name = "Held cup " + UUID.randomUUID();
		UUID tournament;
		UUID game;
		try (ConfigurableApplicationContext first = start(database)) {
			WebTestClient http = http(first);
			try (var one = TestClient.connect(uri(first), stalling("one"));
					var two = TestClient.connect(uri(first), stalling("two"))) {
				one.send(hello("one"));
				two.send(hello("two"));
				one.next(Hello.class, WAIT);
				two.next(Hello.class, WAIT);
				tournament = startedTournament(http, name);
				TestClient black = one.next(Assign.class, WAIT).color() == Color.BLACK ? one : two;
				TestClient white = black == one ? two : one;
				Go blackToMove = black.next(Go.class, WAIT);
				game = blackToMove.gameId();
				http.put().uri("/api/tournaments/{id}/pause", tournament).bodyValue(Map.of("mode", "freeze")).exchange()
					.expectStatus().isOk();

				// black's move under way is still played, then both seats are held
				black.send(new BestMove(game, Color.BLACK, "e7e5", 5));
				assertThat(black.next(Hold.class, WAIT).gameId()).isEqualTo(game);
				assertThat(white.next(Hold.class, WAIT).gameId()).isEqualTo(game);
				awaitPause(http, tournament, true);

				first.close();

				assertThat(one.receivesNo(End.class, Duration.ofMillis(200))).isTrue();
				assertThat(one.closeStatus(WAIT).getCode()).isEqualTo(1012);
			}
		}
		try (ConfigurableApplicationContext second = start(database)) {
			WebTestClient http = http(second);
			@SuppressWarnings("unchecked")
			Map<String, Object> pairing = ((List<Map<String, Object>>) tournament(http, tournament).get("games"))
				.getFirst();
			assertThat(pairing.get("status")).isEqualTo("playing");
			assertThat(pairing.get("gameId")).isEqualTo(game.toString());
			// the start of the server is over a moment before its games are there
			await("the held game is there", () -> http.get().uri("/api/games/{id}", game).exchange()
				.returnResult(Void.class).getStatus().is2xxSuccessful());
			http.get().uri("/api/games/{id}", game).exchange().expectStatus().isOk().expectBody()
				.jsonPath("$.moves.length()").isEqualTo(2)
				.jsonPath("$.held.since").exists();

			try (var one = TestClient.connect(uri(second), new PlayingClient("one", 1));
					var two = TestClient.connect(uri(second), new PlayingClient("two", 2))) {
				one.send(hello("one"));
				two.send(hello("two"));
				assertThat(one.next(Assign.class, WAIT).gameId()).isEqualTo(game);
				assertThat(one.next(Hold.class, WAIT).gameId()).isEqualTo(game);

				http.delete().uri("/api/tournaments/{id}/pause", tournament).exchange().expectStatus().isOk();

				awaitStatus(http, tournament, "finished");
			}
			String pgn = http.get().uri("/api/games/{id}/pgn", game).exchange().expectStatus().isOk()
				.expectBody(String.class).returnResult().getResponseBody();
			assertThat(pgn).containsPattern("1\\. e4 \\{[^}]*\\} e5 \\{[^}]*\\} \\{Paused \\d\\d:\\d\\d–\\d\\d:\\d\\d UTC\\}");
		}
	}

	/**
	 * F53: the machine's updater holds the games, restarts the server twice and lifts the pause: the game goes on as
	 * the same game with its clocks to the millisecond.
	 */
	@Test
	void aGameHeldForMaintenanceGoesOnAfterTwoRestartsWithTheSameClocks() {
		Map<String, Object> database = new HashMap<>();
		EmbeddedDatabase.register((name, value) -> database.put(name, value.get()));
		database.put("bestnode.maintenance.token", TOKEN);
		UUID tournament;
		UUID game;
		List<Integer> clocks;
		try (ConfigurableApplicationContext first = start(database)) {
			WebTestClient http = http(first);
			try (var one = TestClient.connect(uri(first), stalling("one"));
					var two = TestClient.connect(uri(first), stalling("two"))) {
				one.send(hello("one"));
				two.send(hello("two"));
				one.next(Hello.class, WAIT);
				two.next(Hello.class, WAIT);
				tournament = startedTournament(http, "Maintenance cup " + UUID.randomUUID());
				TestClient black = one.next(Assign.class, WAIT).color() == Color.BLACK ? one : two;
				Go blackToMove = black.next(Go.class, WAIT);
				game = blackToMove.gameId();

				assertThat(hold(http)).containsEntry("reached", false).containsEntry("running", 1);
				black.send(new BestMove(game, Color.BLACK, "e7e5", 5));
				awaitHeld(http);
				clocks = clocks(http, game);
				first.close();
			}
		}
		try (ConfigurableApplicationContext second = start(database)) {
			// the machine starts once more before its updater is done
			assertThat(maintenance(http(second))).containsEntry("reached", true).containsEntry("held", 1);
		}
		try (ConfigurableApplicationContext third = start(database)) {
			WebTestClient http = http(third);
			try (var one = TestClient.connect(uri(third), stalling("one"));
					var two = TestClient.connect(uri(third), stalling("two"))) {
				one.send(hello("one"));
				two.send(hello("two"));
				Assign assign = one.next(Assign.class, WAIT);
				assertThat(assign.gameId()).isEqualTo(game);
				TestClient white = assign.color() == Color.WHITE ? one : two;
				assertThat(white.next(Hold.class, WAIT).gameId()).isEqualTo(game);
				assertThat(white.receivesNo(Go.class, Duration.ofMillis(500))).as("still held").isTrue();

				http.delete().uri("/api/site/maintenance").header("X-Maintenance-Token", TOKEN).exchange()
					.expectStatus().isOk();

				Go go = white.next(Go.class, WAIT);
				assertThat(go.moves()).containsExactly("e2e4", "e7e5");
				assertThat(List.of((int) go.whiteMs(), (int) go.blackMs())).isEqualTo(clocks);
			}
			http.post().uri("/api/tournaments/{id}/cancel", tournament).exchange().expectStatus().isOk();
		}
	}

	private static final String TOKEN = "a-token-of-at-least-32-characters-for-tests";

	private static Map<String, Object> hold(WebTestClient http) {
		return http.put().uri("/api/site/maintenance").header("X-Maintenance-Token", TOKEN)
			.bodyValue(Map.of("until", Instant.now().plus(Duration.ofMinutes(30)).toString())).exchange()
			.expectStatus().isOk().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
	}

	private static Map<String, Object> maintenance(WebTestClient http) {
		return http.get().uri("/api/site/maintenance").header("X-Maintenance-Token", TOKEN).exchange()
			.expectStatus().isOk().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
	}

	private static void awaitHeld(WebTestClient http) {
		await("the game is held", () -> Boolean.TRUE.equals(maintenance(http).get("reached")));
	}

	private static void await(String what, BooleanSupplier condition) {
		long until = System.nanoTime() + WAIT.toNanos();
		while (!condition.getAsBoolean()) {
			assertThat(System.nanoTime()).as(what + " in time").isLessThan(until);
			try {
				Thread.sleep(100);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("interrupted", e);
			}
		}
	}

	/** White's and black's clock as they stand. */
	@SuppressWarnings("unchecked")
	private static List<Integer> clocks(WebTestClient http, UUID game) {
		Map<String, Object> view = http.get().uri("/api/games/{id}", game).exchange().expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		var clocks = (Map<String, Object>) view.get("clocks");
		return List.of((Integer) clocks.get("whiteMs"), (Integer) clocks.get("blackMs"));
	}

	private static void awaitPause(WebTestClient http, UUID id, boolean reached) {
		long until = System.nanoTime() + Duration.ofSeconds(15).toNanos();
		while (true) {
			@SuppressWarnings("unchecked")
			Map<String, Object> pause = (Map<String, Object>) tournament(http, id).get("pause");
			if (pause != null && Boolean.valueOf(reached).equals(pause.get("reached"))) {
				return;
			}
			assertThat(System.nanoTime()).as("the pause is reached in time").isLessThan(until);
			try {
				Thread.sleep(100);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("interrupted", e);
			}
		}
	}

	/** Answers hello, pings and assignments, and moves 1. e4 as white; then it never moves again. */
	private static Function<Message, Flux<Message>> stalling(String engine) {
		return message -> switch (message) {
			case Hello hello -> Flux.just(new Engines(List.of(new EngineDescription(engine, engine + " 1.0", "tests",
					List.of()).withFootprint(PlayingClient.FOOTPRINT)), PlayingClient.ONE_GAME));
			case Ping ping -> Flux.just(new Pong(ping.nonce()));
			case Assign assign -> Flux.just(new Ready(assign.gameId(), assign.color()));
			case Go go -> go.moves().isEmpty() ? Flux.just(new BestMove(go.gameId(), go.color(), "e2e4", 5))
					: Flux.empty();
			default -> Flux.empty();
		};
	}

	private static UUID startedTournament(WebTestClient http, String name) {
		Map<String, Object> created = http.post()
			.uri("/api/tournaments")
			.bodyValue(Map.of("name", name, "initialMs", 60_000, "incrementMs", 0, "openSlots", 2))
			.exchange()
			.expectStatus()
			.isCreated()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			})
			.returnResult()
			.getResponseBody();
		UUID id = UUID.fromString((String) created.get("id"));
		for (String client : List.of("one", "two")) {
			http.post().uri("/api/tournaments/{id}/entries", id).bodyValue(Map.of("client", "yolo/" + client, "engine", client))
				.exchange().expectStatus().isOk();
		}
		http.post().uri("/api/tournaments/{id}/start", id).exchange().expectStatus().isOk();
		return id;
	}

	private static Map<String, Object> tournament(WebTestClient http, UUID id) {
		return http.get().uri("/api/tournaments/{id}", id).exchange().expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			})
			.returnResult()
			.getResponseBody();
	}

	private static void awaitStatus(WebTestClient http, UUID id, String status) {
		long until = System.nanoTime() + Duration.ofSeconds(60).toNanos();
		while (!status.equals(tournament(http, id).get("status"))) {
			assertThat(System.nanoTime()).as("the tournament is " + status + " in time").isLessThan(until);
			try {
				Thread.sleep(100);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("interrupted", e);
			}
		}
	}

	private static Hello hello(String name) {
		return new Hello(Version.current(), "test-client", name, null);
	}

	private static ConfigurableApplicationContext start(Map<String, Object> database) {
		Map<String, Object> properties = new HashMap<>(database);
		properties.put("server.port", 0);
		properties.put("bestnode.account.yolo", true);
		properties.put("bestnode.link.ping-interval", "200ms");
		String[] args = properties.entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue()).toArray(String[]::new);
		return new SpringApplicationBuilder(BestNodeServerApplication.class).run(args);
	}

	private static WebTestClient http(ConfigurableApplicationContext context) {
		// yolo mode: everyone is the admin, but the CSRF cookie and header are needed as from the web UI (F05)
		return WebTestClient.bindToServer()
			.baseUrl("http://localhost:" + port(context))
			.responseTimeout(WAIT)
			.defaultCookie("XSRF-TOKEN", "restart")
			.defaultHeader("X-XSRF-TOKEN", "restart")
			.build();
	}

	private static URI uri(ConfigurableApplicationContext context) {
		return URI.create("ws://localhost:" + port(context) + "/ws/client");
	}

	private static int port(ConfigurableApplicationContext context) {
		return ((WebServerApplicationContext) context).getWebServer().getPort();
	}
}
