package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.game.GameSummary;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.StoredGame;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StoredGameViewTests {

	@ParameterizedTest(name = "{0} {1}: white {2}, black {3}")
	@CsvSource({ "NORMAL, 1, 59000, 60000", "NORMAL, 2, 59000, 58000", "TIME_FORFEIT, 1, 59000, 0",
			"TIME_FORFEIT, 2, 0, 58000" })
	void takesTheClocksFromTheLastMovesAndZeroForTheSideWhoseFlagFell(Termination termination, int moves,
			long whiteMs, long blackMs) {
		List<PlayedMove> played = List.of(new PlayedMove("e2e4", "e4", 59_000, 2_000, 0, null),
				new PlayedMove("e7e5", "e5", 58_000, 3_000, 0, null));
		var header = GameFixtures.header(UUID.randomUUID(), Instant.parse("2026-12-12T10:00:00Z"));
		var game = new StoredGame(new GameSummary(header, Result.DRAW, termination, Instant.now(), moves),
				played.subList(0, moves));

		GameView view = LiveController.view(game);

		assertThat(view.clocks().whiteMs()).isEqualTo(whiteMs);
		assertThat(view.clocks().blackMs()).isEqualTo(blackMs);
		assertThat(view.end().whiteMs()).isEqualTo(whiteMs);
		assertThat(view.end().blackMs()).isEqualTo(blackMs);
	}
}
