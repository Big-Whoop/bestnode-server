package ch.fahsel.bestnode.server.book;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.book.BookReader.Candidate;
import ch.fahsel.bestnode.server.book.BookReader.Read;
import ch.fahsel.bestnode.server.game.Chess960;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Reading openings from EPD lines and PGN games (F19). */
class BookReaderTests {

	@Test
	void readsAnEpdLineWithOrWithoutCountersAndItsName() {
		assertThat(opening(BookReader.epd(1, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - id \"King pawn\";",
				Variant.STANDARD)))
			.isEqualTo(new Candidate("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", List.of(),
					"King pawn"));
		assertThat(opening(BookReader.epd(2, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1",
				Variant.STANDARD))
			.fen()).endsWith("- 0 1");
		assertThat(opening(BookReader.epd(3,
				"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - hmvc 0; fmvn 1; c0 \"a; b\";", Variant.STANDARD)))
			.satisfies(read -> {
				assertThat(read.fen()).endsWith("- 0 1");
				assertThat(read.name()).isEqualTo("a; b");
			});
	}

	@Test
	void skipsEmptyLinesAndCommentsAndReportsBadLines() {
		assertThat(BookReader.epd(1, "   ", Variant.STANDARD)).isEmpty();
		assertThat(BookReader.epd(1, "# a comment", Variant.STANDARD)).isEmpty();
		assertThat(problem(BookReader.epd(4, "not an epd", Variant.STANDARD))).isEqualTo("not an EPD position");
		assertThat(problem(BookReader.epd(5, "8/8/8/8/8/8/8/8 w - -", Variant.STANDARD)))
			.startsWith("not a playable");
		// a Chess960 position is not a standard one, and the other way round
		String chess960 = Chess960.startFen(0);
		assertThat(problem(BookReader.epd(6, chess960, Variant.STANDARD))).startsWith("not a playable");
		assertThat(opening(BookReader.epd(6, chess960, Variant.CHESS960)).fen()).isEqualTo(chess960);
	}

	@Test
	void readsAPgnGamesMainLineAsUciMovesWithItsName() {
		var game = List.of("[Event \"?\"]", "[ECO \"B90\"]", "", "1. e4 c5 2. O-O-O *");
		assertThat(problem(BookReader.pgn(1, game, Variant.STANDARD))).startsWith("illegal move O-O-O");
		var playable = List.of("[Opening \"Sicilian\"]", "[Variation \"Najdorf\"]", "",
				"1. e4 {best by test} c5 2. Nf3 (2. Nc3 Nc6) d6 3. d4 cxd4 4. Nxd4 Nf6 5. Nc3 a6 $1 1/2-1/2");
		assertThat(opening(BookReader.pgn(1, playable, Variant.STANDARD))).isEqualTo(new Candidate(Notation.START_FEN,
				List.of("e2e4", "c7c5", "g1f3", "d7d6", "d2d4", "c5d4", "f3d4", "g8f6", "b1c3", "a7a6"),
				"Sicilian, Najdorf"));
		assertThat(opening(BookReader.pgn(1, List.of("[ECO \"C20\"]", "1. e4 e5"), Variant.STANDARD)).name())
			.isEqualTo("C20");
	}

	@Test
	void readsCastlesAndPromotionsAndFromAFenTag() {
		var castles = List.of("1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O Nf6");
		assertThat(opening(BookReader.pgn(1, castles, Variant.STANDARD)).moves()).contains("e1g1");
		var promotion = List.of("[FEN \"8/P6k/8/8/8/8/8/K7 w - - 0 1\"]", "1. a8=Q Kg6");
		assertThat(opening(BookReader.pgn(1, promotion, Variant.STANDARD)).moves()).containsExactly("a7a8q", "h7g6");
	}

	@Test
	void readsAChess960GameAndSkipsGamesOfAnotherVariant() {
		String fen = Chess960.startFen(0);
		var chess960 = List.of("[Variant \"Chess960\"]", "[FEN \"" + fen + "\"]", "1. b3 b6");
		assertThat(opening(BookReader.pgn(1, chess960, Variant.CHESS960)))
			.isEqualTo(new Candidate(fen, List.of("b2b3", "b7b6"), null));
		assertThat(problem(BookReader.pgn(1, chess960, Variant.STANDARD))).contains("Chess960");
		assertThat(problem(BookReader.pgn(1, List.of("[Variant \"atomic\"]", "1. e4"), Variant.STANDARD)))
			.contains("atomic");
		// a Chess960 book also takes a game without the tag
		assertThat(opening(BookReader.pgn(1, List.of("[FEN \"" + fen + "\"]", "1. b3"), Variant.CHESS960)).moves())
			.containsExactly("b2b3");
	}

	@Test
	void takesLichessGamesFromAPositionAsTheBooksVariant() {
		var lichess = List.of("[Variant \"From Position\"]", "[FEN \"" + Notation.START_FEN + "\"]", "1. e4");
		assertThat(opening(BookReader.pgn(1, lichess, Variant.STANDARD)).moves()).containsExactly("e2e4");
	}

	@Test
	void skipsALineThatEndsTheGame() {
		assertThat(problem(BookReader.pgn(1, List.of("1. f3 e5 2. g4 Qh4#"), Variant.STANDARD)))
			.isEqualTo("the line ends the game");
		assertThat(BookReader.pgn(1, List.of("", " "), Variant.STANDARD)).isEmpty();
	}

	@Test
	void stripsCommentsVariationsNagsNumbersAndResults() {
		assertThat(BookReader.sanTokens("1. e4 {a ( b} e5 ; rest of line\n2. Nf3 (2. f4 (2. d4)) 2... Nc6 $14 ! 1-0"))
			.containsExactly("e4", "e5", "Nf3", "Nc6");
	}

	@Test
	void acceptsCastlingRightsOnlyWithKingAndRookInPlace() {
		assertThat(BookReader.castlesInPlace(Notation.START_FEN, Variant.STANDARD)).isTrue();
		assertThat(BookReader.castlesInPlace("r3k3/8/8/8/8/8/8/4K2R w Kq - 0 1", Variant.STANDARD)).isTrue();
		assertThat(BookReader.castlesInPlace("r3k3/8/8/8/8/8/8/4K2R w KQq - 0 1", Variant.STANDARD)).isFalse();
		assertThat(BookReader.castlesInPlace("1r2k3/8/8/8/8/8/8/4K2R w Kq - 0 1", Variant.STANDARD)).isFalse();
	}

	private static Candidate opening(Optional<Read> read) {
		assertThat(read).isPresent();
		assertThat(read.get().problem()).isNull();
		return read.get().opening();
	}

	private static String problem(Optional<Read> read) {
		assertThat(read).isPresent();
		return read.get().problem();
	}
}
