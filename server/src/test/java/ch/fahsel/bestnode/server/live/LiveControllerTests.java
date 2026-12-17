package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.game.GameStore;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LiveControllerTests {

	private static final ParameterizedTypeReference<ServerSentEvent<JsonNode>> EVENT = new ParameterizedTypeReference<>() {
	};

	@LocalServerPort
	private int port;

	@Autowired
	private GameEvents events;

	@Autowired
	private GameStore store;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
		registry.add("bestnode.live.start-wait", () -> "1s");
	}

	private WebTestClient http() {
		return WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(Duration.ofSeconds(10))
			.build();
	}

	@Test
	void streamsARunningGameFromItsSnapshotToItsEnd() {
		UUID id = UUID.randomUUID();
		start(id);
		publish(new GameEvent.PlayStarted(id, Instant.now()));
		publish(new GameEvent.MoveMade(id, 1, Color.WHITE, new PlayedMove("e2e4", "e4", 59_500, 1_500, 0, null), "fen",
				59_500, 60_000));

		Flux<ServerSentEvent<JsonNode>> stream = http().get()
			.uri("/api/games/{id}/events", id)
			.accept(MediaType.TEXT_EVENT_STREAM)
			.exchange()
			.expectStatus()
			.isOk()
			.returnResult(EVENT)
			.getResponseBody();

		StepVerifier.create(stream)
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				assertThat(event.data().get("moves").get(0).get("san").asString()).isEqualTo("e4");
				assertThat(event.data().get("clocks").get("running").asString()).isEqualTo("black");
				assertThat(event.data().get("header").get("white").get("idName").asString()).isEqualTo("one 1.0");
			})
			.then(() -> publish(LiveGameTests.info(id, 1, Color.BLACK, "e7e5", "e5")))
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("pv");
				assertThat(event.data().get("lines").get(0).get("san").get(0).asString()).isEqualTo("e5");
			})
			.then(() -> publish(new GameEvent.MoveMade(id, 2, Color.BLACK,
					new PlayedMove("e7e5", "e5", 59_000, 2_000, 0, null), "fen-2", 59_500, 59_000)))
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("move");
				assertThat(event.data().get("fen").asString()).isEqualTo("fen-2");
				assertThat(event.data().get("thinkMs").asLong()).isEqualTo(2_000);
			})
			.assertNext(event -> assertThat(event.event()).isEqualTo("clocks"))
			.then(() -> publish(new GameEvent.GameEnded(id, Result.DRAW, ch.fahsel.bestnode.protocol.Termination.NORMAL,
					"stalemate", 1, 2)))
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("gameEnded");
				assertThat(event.data().get("result").asString()).isEqualTo("1/2-1/2");
			})
			.expectComplete()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void listsRunningGamesAndShowsOne() {
		UUID id = UUID.randomUUID();
		start(id);
		publish(new GameEvent.MoveMade(id, 1, Color.WHITE, new PlayedMove("d2d4", "d4", 59_500, 1_500, 0, null), "fen",
				59_500, 60_000));

		List<GameListEntry> running = list("/api/games?status=running");
		assertThat(running).filteredOn(entry -> entry.header().id().equals(id)).singleElement().satisfies(entry -> {
			assertThat(entry.status()).isEqualTo(GameStatus.RUNNING);
			assertThat(entry.moves()).isEqualTo(1);
			assertThat(entry.toMove()).isEqualTo(Color.BLACK);
		});

		GameView view = http().get().uri("/api/games/{id}", id).exchange().expectStatus().isOk()
			.expectBody(GameView.class).returnResult().getResponseBody();
		assertThat(view.moves()).extracting(MoveView::uci).containsExactly("d2d4");
	}

	@Test
	void listsFinishedGamesNewestFirstInPagesAndShowsAStoredGame() {
		Instant base = Instant.parse("2100-01-01T00:00:00Z").plusSeconds(System.nanoTime() % 1_000_000 * 100);
		UUID oldest = save(base, List.of());
		UUID middle = save(base.plusSeconds(10), List.of());
		UUID newest = save(base.plusSeconds(20), List.of(new PlayedMove("e2e4", "e4", 59_000, 2_000, 0, null),
				new PlayedMove("e7e5", "e5", 58_000, 3_000, 0, null)));

		assertThat(list("/api/games?status=finished&size=2&page=0")).extracting(entry -> entry.header().id())
			.containsExactly(newest, middle);
		assertThat(list("/api/games?status=finished&size=2&page=1")).extracting(entry -> entry.header().id())
			.first()
			.isEqualTo(oldest);
		assertThat(list("/api/games?status=finished&size=1")).singleElement().satisfies(entry -> {
			assertThat(entry.status()).isEqualTo(GameStatus.FINISHED);
			assertThat(entry.moves()).isEqualTo(2);
			assertThat(entry.end().result()).isEqualTo(Result.WHITE_WINS);
		});

		GameView view = http().get().uri("/api/games/{id}", newest).exchange().expectStatus().isOk()
			.expectBody(GameView.class).returnResult().getResponseBody();
		assertThat(view.moves()).extracting(MoveView::ply).containsExactly(1, 2);
		assertThat(view.moves()).extracting(MoveView::color).containsExactly(Color.WHITE, Color.BLACK);
		assertThat(view.clocks().whiteMs()).isEqualTo(59_000);
		assertThat(view.clocks().blackMs()).isEqualTo(58_000);

		StepVerifier.create(http().get().uri("/api/games/{id}/events", newest).accept(MediaType.TEXT_EVENT_STREAM)
			.exchange().expectStatus().isOk().returnResult(EVENT).getResponseBody())
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				assertThat(event.data().get("status").asString()).isEqualTo("finished");
			})
			.expectComplete()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void pagesThroughRunningAndFinishedGamesWithTheirTotal() {
		Instant base = Instant.parse("2200-01-01T00:00:00Z").plusSeconds(System.nanoTime() % 1_000_000 * 100);
		UUID oldest = save(base, List.of());
		UUID middle = save(base.plusSeconds(10), List.of());
		UUID newest = save(base.plusSeconds(20), List.of());

		LiveController.GamePage first = page("/api/games/page?status=finished&size=2&page=0");
		assertThat(first.games()).extracting(entry -> entry.header().id()).containsExactly(newest, middle);
		assertThat(first.total()).isGreaterThanOrEqualTo(3);
		assertThat(first.page()).isZero();
		assertThat(first.pageSize()).isEqualTo(2);
		assertThat(page("/api/games/page?status=finished&size=2&page=1").games()).extracting(entry -> entry.header().id())
			.first()
			.isEqualTo(oldest);

		UUID one = UUID.randomUUID();
		UUID two = UUID.randomUUID();
		start(one);
		start(two);
		LiveController.GamePage running = page("/api/games/page?status=running&size=1");
		assertThat(running.games()).hasSize(1);
		assertThat(running.total()).isGreaterThanOrEqualTo(2);
		List<UUID> all = new java.util.ArrayList<>();
		for (int at = 0; at < running.total(); at++) {
			all.addAll(page("/api/games/page?status=running&size=1&page=" + at).games().stream()
				.map(entry -> entry.header().id()).toList());
		}
		assertThat(all).contains(one, two).doesNotHaveDuplicates();

		http().get().uri("/api/games/page?status=paused").exchange().expectStatus().isBadRequest();
		http().get().uri("/api/games/page?status=running&size=101").exchange().expectStatus().isBadRequest();
		http().get().uri("/api/games/page?status=finished&page=-1").exchange().expectStatus().isBadRequest();
	}

	@Test
	void waitsForAGameAskedForJustBeforeItStarts() {
		// A page following into a game opens its stream as soon as the tournament names the game, which can be a
		// moment before the game has started.
		UUID id = UUID.randomUUID();
		Mono.delay(Duration.ofMillis(300)).doOnNext(tick -> start(id)).subscribe();

		Flux<ServerSentEvent<JsonNode>> stream = http().get()
			.uri("/api/games/{id}/events", id)
			.accept(MediaType.TEXT_EVENT_STREAM)
			.exchange()
			.expectStatus()
			.isOk()
			.returnResult(EVENT)
			.getResponseBody();

		StepVerifier.create(stream)
			.assertNext(event -> {
				assertThat(event.event()).isEqualTo("snapshot");
				assertThat(event.data().get("header").get("id").asString()).isEqualTo(id.toString());
			})
			.thenCancel()
			.verify(Duration.ofSeconds(10));
	}

	@Test
	void answersNotFoundAndBadRequest() {
		UUID unknown = UUID.randomUUID();
		http().get().uri("/api/games/{id}", unknown).exchange().expectStatus().isNotFound();
		http().get().uri("/api/games/{id}/events", unknown).accept(MediaType.TEXT_EVENT_STREAM).exchange()
			.expectStatus().isNotFound();
		http().get().uri("/api/games?status=paused").exchange().expectStatus().isBadRequest();
		http().get().uri("/api/games?size=101").exchange().expectStatus().isBadRequest();
		http().get().uri("/api/games?page=-1").exchange().expectStatus().isBadRequest();
	}

	@Test
	void servesTheWebUiForItsOwnRoutesAndItsAssets() {
		String index = http().get().uri("/").exchange().expectStatus().isOk().expectBody(String.class).returnResult()
			.getResponseBody();
		assertThat(index).contains("<div id=\"root\"></div>");
		http().get().uri("/games/{id}", UUID.randomUUID()).exchange().expectStatus().isOk()
			.expectHeader().contentTypeCompatibleWith(MediaType.TEXT_HTML)
			.expectBody(String.class).isEqualTo(index);
		for (String page : List.of("/games", "/rankings", "/rankings/chess960", "/rankings/standard/users",
				"/rankings/standard/setups/42", "/rankings/standard/setups/peter/ryzen/sf")) {
			http().get().uri(page).exchange().expectStatus().isOk().expectBody(String.class).isEqualTo(index);
		}
		var asset = java.util.regex.Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(index);
		assertThat(asset.find()).isTrue();
		http().get().uri(asset.group(1)).exchange().expectStatus().isOk();
	}

	private void start(UUID id) {
		publish(new GameEvent.GameStarted(id, GameFixtures.header(id, Instant.now())));
	}

	private void publish(GameEvent event) {
		GameFixtures.publish(events, event);
	}

	private UUID save(Instant startedAt, List<PlayedMove> moves) {
		UUID id = UUID.randomUUID();
		GameFixtures.save(store, GameFixtures.finished(id, startedAt, Result.WHITE_WINS, moves))
			.block(Duration.ofSeconds(10));
		return id;
	}

	private LiveController.GamePage page(String uri) {
		return http().get().uri(uri).exchange().expectStatus().isOk().expectBody(LiveController.GamePage.class)
			.returnResult()
			.getResponseBody();
	}

	private List<GameListEntry> list(String uri) {
		return http().get().uri(uri).exchange().expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<List<GameListEntry>>() {
			})
			.returnResult()
			.getResponseBody();
	}
}
