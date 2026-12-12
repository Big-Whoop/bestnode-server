package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class GameStoreTests {

	@Autowired
	private GameStore store;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void storesAGameOfAnEngineThatReportedNoId() {
		var nameless = new TestPlayer("w", new EngineDescription("one", null, null, List.of()), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, nameless, new TestPlayer("b", "two"), Notation.START_FEN,
				new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "stalemate", List.of(), Instant.now(),
				Instant.now(), true);

		store.save(game).block(Duration.ofSeconds(10));

		assertThat(store.pgn(setup.id()).block(Duration.ofSeconds(10))).contains("[White \"one (w)\"]")
			.doesNotContain("WhiteEngine");
		assertThat(store.games().collectList().block(Duration.ofSeconds(10))).extracting(GameSummary::id)
			.contains(setup.id());
	}
}
