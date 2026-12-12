package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.PlayingClient;
import ch.fahsel.bestnode.server.support.TestClient;
import com.github.bhlangonijr.chesslib.game.Game;
import com.github.bhlangonijr.chesslib.pgn.PgnHolder;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** A two-game match between two clients over real WebSockets, stored in the embedded database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.clients[0].name=white-box", "bestnode.clients[0].token=" + MatchTests.WHITE_TOKEN,
				"bestnode.clients[1].name=black-box", "bestnode.clients[1].token=" + MatchTests.BLACK_TOKEN,
				"bestnode.site-name=BestNode tests", "bestnode.match.enabled=true",
				"bestnode.match.white.client=white-box", "bestnode.match.white.engine=alpha",
				"bestnode.match.black.client=black-box", "bestnode.match.black.engine=beta", "bestnode.match.games=2",
				"bestnode.match.time=30s", "bestnode.match.increment=0s", "bestnode.link.ping-interval=200ms" })
class MatchTests {

	static final String WHITE_TOKEN = "white-white-white-white-white-white";

	static final String BLACK_TOKEN = "black-black-black-black-black-black";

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
	void waitsForBothEnginesThenPlaysAndStoresEveryGameWithColoursSwapped() throws Exception {
		WebTestClient http = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
		try (var white = TestClient.connect(uri(), new PlayingClient("alpha", 1));
				var black = TestClient.connect(uri(), new PlayingClient("beta", 2))) {
			white.send(PlayingClient.hello(WHITE_TOKEN));
			assertThat(white.receivesNo(Assign.class, Duration.ofSeconds(1))).isTrue();
			try (var wrongEngine = TestClient.connect(uri(), new PlayingClient("gamma", 3))) {
				wrongEngine.send(PlayingClient.hello(BLACK_TOKEN));
				assertThat(white.receivesNo(Assign.class, Duration.ofSeconds(1))).isTrue();
			}
			Thread.sleep(200);

			black.send(PlayingClient.hello(BLACK_TOKEN));

			assertThat(white.next(Assign.class, WAIT).color()).isEqualTo(Color.WHITE);
			white.next(End.class, Duration.ofSeconds(60));
			assertThat(white.next(Assign.class, WAIT).color()).isEqualTo(Color.BLACK);
			white.next(End.class, Duration.ofSeconds(60));
		}

		List<GameSummary> games = awaitGames(http, 2);
		assertThat(games).extracting(GameSummary::white).containsExactly("beta (black-box)", "alpha (white-box)");
		for (GameSummary game : games) {
			String pgn = http.get()
				.uri("/api/games/{id}/pgn", game.id())
				.exchange()
				.expectStatus()
				.isOk()
				.expectHeader()
				.contentType("application/x-chess-pgn")
				.expectBody(String.class)
				.returnResult()
				.getResponseBody();
			assertThat(pgn).contains("[Site \"BestNode tests\"]", "[White \"" + game.white() + "\"]", "[%clk 0:00:");
			Game read = readBack(pgn);
			assertThat(read.getResult().getDescription()).isEqualTo(game.result());
			assertThat(read.getHalfMoves()).isNotEmpty();
		}
		http.get().uri("/api/games/{id}/pgn", java.util.UUID.randomUUID()).exchange().expectStatus().isNotFound();
	}

	private static List<GameSummary> awaitGames(WebTestClient http, int count) throws InterruptedException {
		for (int attempt = 0; attempt < 100; attempt++) {
			List<GameSummary> games = http.get()
				.uri("/api/games")
				.exchange()
				.expectStatus()
				.isOk()
				.expectBody(new ParameterizedTypeReference<List<GameSummary>>() {
				})
				.returnResult()
				.getResponseBody();
			// The database is shared with other tests; only this match's games count.
			List<GameSummary> ours = games == null ? List.of()
					: games.stream().filter(game -> game.white().endsWith("-box)")).toList();
			if (ours.size() == count) {
				return ours;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("the games were not stored");
	}

	private Game readBack(String pgn) throws Exception {
		Path file = Files.createTempFile(directory, "game", ".pgn");
		Files.writeString(file, pgn);
		var holder = new PgnHolder(file.toString());
		holder.loadPgn();
		Game game = holder.getGames().getFirst();
		game.loadMoveText();
		return game;
	}

	private URI uri() {
		return URI.create("ws://localhost:" + port + "/ws/client");
	}
}
