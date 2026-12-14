package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Go;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
