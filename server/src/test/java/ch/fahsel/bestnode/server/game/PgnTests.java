package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import com.github.bhlangonijr.chesslib.game.Game;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.pgn.PgnHolder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PgnTests {

	@TempDir
	Path directory;

	@Test
	void writesTagsMovesAndClocksThatChesslibReadsBack() throws Exception {
		var game = game("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
				List.of("f2f3", "e7e5", "g2g4", "d8h4"));

		String pgn = Pgn.write(game, "BestNode test");

		assertThat(pgn).contains("[Event \"BestNode match\"]", "[Site \"BestNode test\"]", "[Round \"3\"]",
				"[White \"one (w)\"]", "[Black \"two (b)\"]", "[Result \"0-1\"]", "[TimeControl \"60+1\"]",
				"[Termination \"normal\"]", "[WhiteEngine \"one 1.0\"]", "[BlackEngine \"two 1.0\"]",
				"1. f3 {[%clk 0:00:59.0]} e5 {[%clk 0:00:58.0]} 2. g4 {[%clk 0:00:57.0]}\nQh4# {[%clk 0:00:56.0]} 0-1\n")
			.doesNotContain("[FEN");
		Game read = readBack(pgn);
		assertThat(read.getResult().getDescription()).isEqualTo("0-1");
		assertThat(read.getHalfMoves()).extracting(Move::toString).containsExactly("f2f3", "e7e5", "g2g4", "d8h4");
	}

	@Test
	void writesTheStartPositionOfASetUpGame() throws Exception {
		var game = game("k7/8/8/8/8/8/1p6/K7 b - - 0 40", List.of("b2b1q", "a1b1"));

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("[SetUp \"1\"]", "[FEN \"k7/8/8/8/8/8/1p6/K7 b - - 0 40\"]",
				"40... b1=Q+ {[%clk 0:00:59.0]} 41. Kxb1");
		assertThat(readBack(pgn).getHalfMoves()).extracting(Move::toString).containsExactly("b2b1q", "a1b1");
	}

	@Test
	void leavesOutAnEngineIdTheEngineDidNotReportAndControlCharacters() {
		var nameless = new TestPlayer("w\nx", new ch.fahsel.bestnode.protocol.EngineDescription("one", null, null,
				List.of()), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, nameless, new TestPlayer("b", "two"),
				ch.fahsel.bestnode.protocol.Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.ABANDONED, "x", List.of(), Instant.now(),
				Instant.now(), true);

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).doesNotContain("WhiteEngine").contains("[White \"one (w x)\"]", "[BlackEngine \"two 1.0\"]");
	}

	@Test
	void formatsClocks() {
		assertThat(Pgn.clock(3_723_456)).isEqualTo("1:02:03.4");
		assertThat(Pgn.clock(-5)).isEqualTo("0:00:00.0");
	}

	private static FinishedGame game(String fen, List<String> uci) {
		var setup = new GameSetup(UUID.randomUUID(), 3, new TestPlayer("w", "one"), new TestPlayer("b", "two"), fen,
				new TimeControl(60_000, 1_000));
		List<PlayedMove> moves = new java.util.ArrayList<>();
		for (int i = 0; i < uci.size(); i++) {
			moves.add(new PlayedMove(uci.get(i), 59_000 - 1_000L * i, 2_000, 0));
		}
		return new FinishedGame(setup, Result.BLACK_WINS, Termination.NORMAL, "checkmate", moves,
				Instant.parse("2026-12-12T10:00:00Z"), Instant.parse("2026-12-12T10:01:00Z"), true);
	}

	private Game readBack(String pgn) throws Exception {
		Path file = directory.resolve("game.pgn");
		Files.writeString(file, pgn);
		var holder = new PgnHolder(file.toString());
		holder.loadPgn();
		Game game = holder.getGames().getFirst();
		game.loadMoveText();
		return game;
	}
}
