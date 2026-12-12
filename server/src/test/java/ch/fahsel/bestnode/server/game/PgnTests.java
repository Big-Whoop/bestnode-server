package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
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
				"[White \"w/one (one 1.0)\"]", "[Black \"b/two (two 1.0)\"]", "[Result \"0-1\"]", "[TimeControl \"60+1\"]",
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

		assertThat(pgn).doesNotContain("WhiteEngine").contains("[White \"w x/one\"]", "[BlackEngine \"two 1.0\"]");
	}

	@Test
	void writesEachMoversEvaluationFromWhitesViewThatChesslibReadsBack() throws Exception {
		var whiteLine = new AnalysisLine(1, 20, 30, new Score(35, null, null), 1L, 1L, 1L, List.of("f2f3"),
				List.of("f3"));
		var blackLine = new AnalysisLine(1, 24, 30, new Score(-120, null, null), 1L, 1L, 1L, List.of("e7e5"),
				List.of("e5"));
		var mateLine = new AnalysisLine(1, 3, 3, new Score(null, 1, Score.Bound.LOWER), 1L, 1L, 1L, List.of("d8h4"),
				List.of("Qh4#"));
		var game = game(ch.fahsel.bestnode.protocol.Notation.START_FEN, List.of("f2f3", "e7e5", "g2g4", "d8h4"),
				java.util.Map.of(0, new Analysis(0, Color.WHITE, List.of(whiteLine)), 1,
						new Analysis(1, Color.BLACK, List.of(blackLine)), 3,
						new Analysis(3, Color.BLACK, List.of(mateLine))));

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("1. f3 {[%eval 0.35,20] [%clk 0:00:59.0]}", "e5 {[%eval 1.20,24] [%clk 0:00:58.0]}",
				"g4 {[%clk 0:00:57.0]}", "Qh4# {[%eval #-1,3] [%clk 0:00:56.0]}");
		Game read = readBack(pgn);
		assertThat(read.getHalfMoves()).extracting(Move::toString).containsExactly("f2f3", "e7e5", "g2g4", "d8h4");
		assertThat(read.getResult().getDescription()).isEqualTo("0-1");
	}

	@Test
	void formatsClocks() {
		assertThat(Pgn.clock(3_723_456)).isEqualTo("1:02:03.4");
		assertThat(Pgn.clock(-5)).isEqualTo("0:00:00.0");
	}

	private static FinishedGame game(String fen, List<String> uci) {
		return game(fen, uci, java.util.Map.of());
	}

	private static FinishedGame game(String fen, List<String> uci, java.util.Map<Integer, Analysis> analysis) {
		var setup = new GameSetup(UUID.randomUUID(), 3, new TestPlayer("w", "one"), new TestPlayer("b", "two"), fen,
				new TimeControl(60_000, 1_000));
		var board = new com.github.bhlangonijr.chesslib.Board();
		board.loadFromFen(fen);
		List<PlayedMove> moves = new java.util.ArrayList<>();
		for (int i = 0; i < uci.size(); i++) {
			var move = new Move(uci.get(i), board.getSideToMove());
			String san = PvLines.san(board.getFen(), move);
			board.doMove(move);
			moves.add(new PlayedMove(uci.get(i), san, 59_000 - 1_000L * i, 2_000, 0, analysis.get(i)));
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
