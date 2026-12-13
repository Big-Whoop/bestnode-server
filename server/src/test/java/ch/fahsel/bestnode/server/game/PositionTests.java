package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PositionTests {

	/**
	 * Chess960 perft to depth 4 of the first 16 positions of the chessprogramming wiki's "Chess960 Perft Results"
	 * (Andrew Grant's set for Ethereal, Shredder-FEN castling rights), checked 2026-12-13.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9; 21; 528; 12189; 326672",
			"2nnrbkr/p1qppppp/8/1ppb4/6PP/3PP3/PPP2P2/BQNNRBKR w HEhe - 1 9; 21; 807; 18002; 667366",
			"b1q1rrkb/pppppppp/3nn3/8/P7/1PPP4/4PPPP/BQNNRKRB w GE - 1 9; 20; 479; 10471; 273318",
			"qbbnnrkr/2pp2pp/p7/1p2pp2/8/P3PP2/1PPP1KPP/QBBNNR1R w hf - 0 9; 22; 593; 13440; 382958",
			"1nbbnrkr/p1p1ppp1/3p4/1p3P1p/3Pq2P/8/PPP1P1P1/QNBBNRKR w HFhf - 0 9; 28; 1120; 31058; 1171749",
			"qnbnr1kr/ppp1b1pp/4p3/3p1p2/8/2NPP3/PPP1BPPP/QNB1R1KR w HEhe - 1 9; 29; 899; 26578; 824055",
			"q1bnrkr1/ppppp2p/2n2p2/4b1p1/2NP4/8/PPP1PPPP/QNB1RRKB w ge - 1 9; 30; 860; 24566; 732757",
			"qbn1brkr/ppp1p1p1/2n4p/3p1p2/P7/6PP/QPPPPP2/1BNNBRKR w HFhf - 0 9; 25; 635; 17054; 465806",
			"qnnbbrkr/1p2ppp1/2pp3p/p7/1P5P/2NP4/P1P1PPP1/Q1NBBRKR w HFhf - 0 9; 24; 572; 15243; 384260",
			"qn1rbbkr/ppp2p1p/1n1pp1p1/8/3P4/P6P/1PP1PPPK/QNNRBB1R w hd - 2 9; 28; 811; 23175; 679699",
			"qnr1bkrb/pppp2pp/3np3/5p2/8/P2P2P1/NPP1PP1P/QN1RBKRB w GDg - 3 9; 33; 823; 26895; 713420",
			"qb1nrkbr/1pppp1p1/1n3p2/p1B4p/8/3P1P1P/PPP1P1P1/QBNNRK1R w HEhe - 0 9; 31; 855; 25620; 735703",
			"qnnbrk1r/1p1ppbpp/2p5/p4p2/2NP3P/8/PPP1PPP1/Q1NBRKBR w HEhe - 0 9; 26; 790; 21238; 642367",
			"1qnrkbbr/1pppppp1/p1n4p/8/P7/1P1N1P2/2PPP1PP/QN1RKBBR w HDhd - 0 9; 37; 883; 32187; 815535",
			"qn1rkrbb/pp1p1ppp/2p1p3/3n4/4P2P/2NP4/PPP2PP1/Q1NRKRBB w FDfd - 1 9; 24; 585; 14769; 356950",
			"bb1qnrkr/pp1p1pp1/1np1p3/4N2p/8/1P4P1/P1PPPP1P/BBNQ1RKR w HFhf - 0 9; 29; 864; 25747; 799727" })
	void countsChess960MovesAsPublished(String fen, long one, long two, long three, long four) {
		var position = Position.of(fen, Variant.CHESS960);

		assertThat(List.of(perft(position, 1), perft(position, 2), perft(position, 3), perft(position, 4)))
			.containsExactly(one, two, three, four);
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1; 20; 400; 8902; 197281",
			"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1; 48; 2039; 97862; 4085603" })
	void countsStandardMovesAsChesslibDoes(String fen, long one, long two, long three, long four) {
		var position = Position.of(fen, Variant.STANDARD);

		assertThat(List.of(perft(position, 1), perft(position, 2), perft(position, 3), perft(position, 4)))
			.containsExactly(one, two, three, four);
	}

	@Test
	void theStandardStartPositionAsChess960CastlesKingOntoRook() {
		var position = Position.of("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", Variant.CHESS960);

		assertThat(position.legalMoves()).contains("e1h1", "e1a1").doesNotContain("e1g1", "e1c1");
		assertThat(position.san("e1h1")).isEqualTo("O-O");
		assertThat(position.san("e1a1")).isEqualTo("O-O-O");
		position.play("e1h1");
		assertThat(position.fen()).isEqualTo("r3k2r/8/8/8/8/8/8/R4RK1 b kq - 1 1");
		position.play("e8a8");
		assertThat(position.fen()).isEqualTo("2kr3r/8/8/8/8/8/8/R4RK1 w - - 2 2");
	}

	@Test
	void tellsALongCastleFromAKingMoveToTheSameSquare() {
		// king b1, rook a1: the long castle ends on c1 like the king move b1c1
		var position = Position.of("6k1/8/8/8/8/8/8/RK6 w A - 0 1", Variant.CHESS960);

		assertThat(position.legalMoves()).contains("b1a1", "b1c1");
		var castled = position.copy();
		castled.play("b1a1");
		assertThat(castled.fen()).isEqualTo("6k1/8/8/8/8/8/8/2KR4 b - - 1 1");
		var moved = position.copy();
		moved.play("b1c1");
		assertThat(moved.fen()).isEqualTo("6k1/8/8/8/8/8/8/R1K5 b - - 1 1");
		assertThat(position.san("b1c1")).isEqualTo("Kc1");
	}

	@Test
	void castlesWithTheKingAlreadyOnItsSquare() {
		var position = Position.of("4k3/8/8/8/8/8/8/6KR w K - 0 1", Variant.CHESS960);

		assertThat(position.legalMoves()).contains("g1h1");
		position.play("g1h1");
		assertThat(position.fen()).isEqualTo("4k3/8/8/8/8/8/8/5RK1 b - - 1 1");
	}

	@Test
	void refusesCastlesThroughAttackedSquaresOrOutOfCheck() {
		// d1 is attacked by the rook on d8: the king b1 may not pass it towards g1
		assertThat(Position.of("3r2k1/8/8/8/8/8/8/1K5R w H - 0 1", Variant.CHESS960).legalMoves()).doesNotContain("b1h1");
		// in check
		assertThat(Position.of("1r4k1/8/8/8/8/8/8/1K5R w H - 0 1", Variant.CHESS960).legalMoves()).doesNotContain("b1h1");
		// the rook on b1 shields c1 from the queen on a1; after the castle the king would stand in check
		assertThat(Position.of("6k1/8/8/8/8/8/8/qRK5 w B - 0 1", Variant.CHESS960).legalMoves()).doesNotContain("c1b1");
		// a piece between
		assertThat(Position.of("6k1/8/8/8/8/8/8/1K3N1R w H - 0 1", Variant.CHESS960).legalMoves()).doesNotContain("b1h1");
	}

	@Test
	void losesCastlingRightsWhenKingOrRookMovesOrTheRookIsTaken() {
		var position = Position.of("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", Variant.CHESS960);

		position.play("h1h8");
		assertThat(position.fen()).isEqualTo("r3k2R/8/8/8/8/8/8/R3K3 b Qq - 0 1");
		position.play("e8d7");
		assertThat(position.fen()).isEqualTo("r6R/3k4/8/8/8/8/8/R3K3 w Q - 1 2");
	}

	@Test
	void writesAFileLetterForARookThatIsNotTheOutermost() {
		var position = Position.of("4k3/8/8/8/8/8/8/1R2K2R w B - 0 1", Variant.CHESS960);

		assertThat(position.fen()).isEqualTo("4k3/8/8/8/8/8/8/1R2K2R w Q - 0 1");
		var inner = Position.of("4k3/8/8/8/8/8/8/R1R1K3 w C - 0 1", Variant.CHESS960);
		assertThat(inner.fen()).isEqualTo("4k3/8/8/8/8/8/8/R1R1K3 w C - 0 1");
	}

	@Test
	void countsRepetitionsInChess960() {
		var position = Position.of(Chess960.startFen(0), Variant.CHESS960);

		for (int i = 0; i < 2; i++) {
			position.play("d1c3");
			position.play("d8c6");
			assertThat(position.isThreefoldRepetition()).isFalse();
			position.play("c3d1");
			position.play("c6d8");
		}
		assertThat(position.isThreefoldRepetition()).isTrue();
	}

	@Test
	void countsAPositionAfterADoublePushLikeAnyOther() {
		var position = Position.of(Chess960.startFen(0), Variant.CHESS960);
		position.play("e2e4");

		for (int i = 0; i < 2; i++) {
			assertThat(position.isThreefoldRepetition()).isFalse();
			position.play("d8c6");
			position.play("d1c3");
			position.play("c6d8");
			position.play("c3d1");
		}
		assertThat(position.isThreefoldRepetition()).isTrue();
	}

	@Test
	void refusesTwoCastlingRightsOnOneSideOfTheKing() {
		assertThatThrownBy(() -> Position.of("1k4rr/8/8/8/8/8/8/1K4RR w HG - 0 1", Variant.CHESS960))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("second right");
		assertThat(Position.of("rk4rr/8/8/8/8/8/8/RK4RR w GA - 0 1", Variant.CHESS960).fen().split(" ")[2])
			.isEqualTo("GQ");
	}

	@Test
	void aCastleThatIsTheOnlyLegalMoveIsNoStalemate() {
		// f1 and f2 are attacked, the bishop is pinned, the pawn blocked: only the castle with the king on g1 is left
		var position = Position.of("k4rr1/8/8/8/8/7p/6BP/6KR w H - 0 1", Variant.CHESS960);

		assertThat(position.legalMoves()).containsExactly("g1h1");
		assertThat(position.isStalemate()).isFalse();
		assertThat(Position.of("k4rr1/8/8/8/8/7p/6BP/6KR w - - 0 1", Variant.CHESS960).isStalemate()).isTrue();
	}

	@Test
	void refusesFensThatAreNotOfTheVariant() {
		assertThatThrownBy(() -> Position.of("4k3/8/8/8/8/8/8/1R2K2R w B - 0 1", Variant.STANDARD))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Position.of("4k3/8/8/8/8/8/8/4K2R w A - 0 1", Variant.CHESS960))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(Position.playable(Notation.START_FEN, null)).isTrue();
		assertThat(Position.playable(Chess960.startFen(0), Variant.CHESS960)).isTrue();
		assertThat(Position.playable("4k3/8/8/8/8/8/8/4K2R w A - 0 1", Variant.CHESS960)).isFalse();
	}

	@Test
	void playsTheStandardGameAsBefore() {
		var position = Position.of(Notation.START_FEN, null);

		assertThat(position.san("e2e4")).isEqualTo("e4");
		position.play("e2e4");
		assertThat(position.fen()).isEqualTo("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1");
		assertThat(position.isLegal("e1g1")).isFalse();
		assertThatThrownBy(() -> position.play("e7e4")).isInstanceOf(IllegalArgumentException.class);
	}

	private static long perft(Position position, int depth) {
		List<String> moves = position.legalMoves();
		if (depth == 1) {
			return moves.size();
		}
		long nodes = 0;
		for (String move : moves) {
			var next = position.copy();
			next.play(move);
			nodes += perft(next, depth - 1);
		}
		return nodes;
	}
}
