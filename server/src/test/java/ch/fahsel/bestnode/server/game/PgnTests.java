package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.protocol.Notation;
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
				"[White \"one 1.0 (w)\"]", "[Black \"two 1.0 (b)\"]", "[Result \"0-1\"]", "[TimeControl \"60+1\"]",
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
	void namesEachSideByItsDisplayNameWithItsClient() {
		var named = new TestPlayer("peter/ryzen", new ch.fahsel.bestnode.protocol.EngineDescription("k7m2q9xd",
				"Integral v8", null, List.of(), null, null, null, "Integral (MultiPV 2)", null), (game, color) -> null);
		var setup = new GameSetup(UUID.randomUUID(), 1, named, new TestPlayer("anna/laptop", "sf"),
				ch.fahsel.bestnode.protocol.Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.ABANDONED, "x", List.of(), Instant.now(),
				Instant.now(), true);

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("[White \"Integral (MultiPV 2) (peter/ryzen)\"]", "[WhiteEngine \"Integral v8\"]",
				"[Black \"sf 1.0 (anna/laptop)\"]")
			.doesNotContain("k7m2q9xd");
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
	void writesTheMachineLoadOfBothSidesWhenKnown() {
		var setup = new GameSetup(UUID.randomUUID(), 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "x", List.of(), Instant.now(), Instant.now(),
				true);

		assertThat(Pgn.write(game, "BestNode", new MachineLoad(4, 1))).contains("[WhiteLoad \"4\"]",
				"[BlackLoad \"1\"]");
		assertThat(Pgn.write(game, "BestNode")).doesNotContain("Load");
	}

	@Test
	void namesTheTableOfATablebaseAdjudication() {
		var setup = new GameSetup(UUID.randomUUID(), 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				"4k3/8/8/8/8/8/3r4/3QK3 w - - 5 1", new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.WHITE_WINS, Termination.ADJUDICATION, "tablebase: KQvK, win for white",
				List.of(), Instant.now(), Instant.now(), true);

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("[Termination \"adjudication\"]", "{Adjudicated: tablebase, KQvK, win for white} 1-0");
	}

	@Test
	void namesTheRuleOfAnAdjudicatedGame() {
		var setup = new GameSetup(UUID.randomUUID(), 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"),
				Notation.START_FEN, new TimeControl(60_000, 0));
		var game = new FinishedGame(setup, Result.DRAW, Termination.ADJUDICATION,
				"draw rule: both engines within ±0.20 for 8 moves", List.of(), Instant.now(), Instant.now(), true);

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("[Termination \"adjudication\"]",
				"{Adjudicated: draw rule, both engines within ±0.20 for 8 moves} 1/2-1/2");
	}

	@Test
	void formatsClocks() {
		assertThat(Pgn.clock(3_723_456)).isEqualTo("1:02:03.4");
		assertThat(Pgn.clock(-5)).isEqualTo("0:00:00.0");
	}

	@Test
	void writesAChess960GameWithItsVariantAndCastles() {
		// #105 QNRBBNKR: White castles short with the king already on g1 (g1h1), Black long (g8c8: king to c8,
		// rook to d8)
		String fen = Chess960.startFen(105);
		List<String> uci = List.of("f1g3", "f8g6", "g1h1", "e7e6", "a2a3", "d8e7", "b2b3", "d7d6", "h2h3", "e8d7",
				"a3a4", "g8c8");
		var game = game(fen, uci, java.util.Map.of(), Variant.CHESS960);

		String pgn = Pgn.write(game, "BestNode test");

		assertThat(pgn).contains("[Variant \"Chess960\"]", "[SetUp \"1\"]", "[FEN \"" + fen + "\"]", "2. O-O ",
				"O-O-O");
		// read back: every SAN token is the SAN of one legal move, which leads to the same position as the game
		var replay = Position.of(fen, Variant.CHESS960);
		String movetext = pgn.substring(pgn.indexOf("\n\n") + 2).replaceAll("\\{[^}]*}", " ");
		for (String token : movetext.trim().split("\\s+")) {
			if (token.matches("\\d+\\.+") || token.equals("0-1")) {
				continue;
			}
			String move = replay.legalMoves().stream().filter(candidate -> replay.san(candidate).equals(token))
				.findFirst()
				.orElseThrow();
			replay.play(move);
		}
		var played = Position.of(fen, Variant.CHESS960);
		uci.forEach(played::play);
		assertThat(replay.fen()).isEqualTo(played.fen());
	}

	@Test
	void namesTheNumberPairOfADfrcStartPosition() {
		String fen = Chess960.dfrcStartFen(518, 312);
		String pgn = Pgn.write(game(fen, List.of("e2e4"), java.util.Map.of(), Variant.CHESS960), "https://bestnode.test");

		assertThat(pgn).contains("[Variant \"Chess960\"]", "[FEN \"" + fen + "\"]", "[DFRC \"518/312\"]");
		// an ordinary Chess960 start position has no DFRC tag
		assertThat(Pgn.write(game(Chess960.startFen(105), List.of("e2e4"), java.util.Map.of(), Variant.CHESS960),
				"https://bestnode.test"))
			.doesNotContain("[DFRC");
	}

	@Test
	void writesTheVariantAlsoForTheStandardArrangementInAChess960Game() {
		String pgn = Pgn.write(game(Chess960.startFen(518), List.of("e2e4"), java.util.Map.of(), Variant.CHESS960),
				"BestNode test");

		assertThat(pgn).contains("[Variant \"Chess960\"]", "[FEN \"" + Notation.START_FEN + "\"]");
	}

	@Test
	void marksBookMovesAndNamesTheOpening() throws Exception {
		var setup = new GameSetup(UUID.randomUUID(), null, null, "3", new TestPlayer("w", "one"),
				new TestPlayer("b", "two"), Notation.START_FEN, new TimeControl(60_000, 1_000), 1, false, null, null,
				null, Variant.STANDARD, null, new Opening("Book", 2, "Sicilian", List.of("e2e4", "c7c5")));
		List<PlayedMove> moves = List.of(PlayedMove.book("e2e4", "e4", 60_000), PlayedMove.book("c7c5", "c5", 60_000),
				new PlayedMove("g1f3", "Nf3", 59_000, 2_000, 0, null));
		var game = new FinishedGame(setup, Result.DRAW, Termination.NORMAL, "agreed", moves,
				Instant.parse("2026-12-12T10:00:00Z"), Instant.parse("2026-12-12T10:01:00Z"), true);

		String pgn = Pgn.write(game, "BestNode");

		assertThat(pgn).contains("[Opening \"Sicilian\"]").contains("1. e4 {book} c5 {book} 2. Nf3 {[%clk");
		assertThat(readBack(pgn).getHalfMoves()).hasSize(3);
	}

	@Test
	void writesStagesTimePerMoveAndOddsAsTheStandardAndCutechessDo() {
		var classical = TimeControl.clock(List.of(new TimeControl.Stage(40, 7_200_000, 0),
				new TimeControl.Stage(null, 3_600_000, 15_000)));
		assertThat(Pgn.write(controlled(classical, null), "s")).contains("[TimeControl \"40/7200:3600+15\"]");
		assertThat(Pgn.write(controlled(TimeControl.clock(List.of(new TimeControl.Stage(40, 300_000, 0))), null), "s"))
			.contains("[TimeControl \"40/300\"]");
		assertThat(Pgn.write(controlled(TimeControl.moveTime(5_000), null), "s")).contains("[TimeControl \"5/move\"]");
		var white = new TimeControl(60_000, 1_000);
		assertThat(Pgn.write(controlled(white, white.scaled(200)), "s"))
			.contains("[WhiteTimeControl \"60+1\"]", "[BlackTimeControl \"120+2\"]")
			.doesNotContain("[TimeControl ");
	}

	private static FinishedGame controlled(TimeControl white, TimeControl black) {
		var game = game(Notation.START_FEN, List.of("e2e4"));
		var s = game.setup();
		var setup = new GameSetup(s.id(), s.tournamentId(), s.event(), s.round(), s.white(), s.black(), s.startFen(),
				white, s.multiPv(), s.ponder(), s.whiteStartMs(), s.blackStartMs(), s.continues(), s.variant(),
				s.adjudication(), s.opening(), black, null, null);
		return new FinishedGame(setup, game.result(), game.termination(), game.reason(), game.moves(), game.startedAt(),
				game.endedAt(), game.assigned(), game.interruption(), game.pauses(), game.held(), game.playStartedAt());
	}

	private static FinishedGame game(String fen, List<String> uci) {
		return game(fen, uci, java.util.Map.of());
	}

	private static FinishedGame game(String fen, List<String> uci, java.util.Map<Integer, Analysis> analysis) {
		return game(fen, uci, analysis, Variant.STANDARD);
	}

	private static FinishedGame game(String fen, List<String> uci, java.util.Map<Integer, Analysis> analysis,
			Variant variant) {
		var setup = new GameSetup(UUID.randomUUID(), null, null, "3", new TestPlayer("w", "one"),
				new TestPlayer("b", "two"), fen, new TimeControl(60_000, 1_000), 1, false, null, null, null, variant);
		var board = Position.of(fen, variant);
		List<PlayedMove> moves = new java.util.ArrayList<>();
		for (int i = 0; i < uci.size(); i++) {
			String san = board.san(uci.get(i));
			board.play(uci.get(i));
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
