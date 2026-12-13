package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class NotationTests {

	@ParameterizedTest
	@ValueSource(strings = { "e2e4", "e7e8q", "a7a8n", "e1g1", "h1a8" })
	void acceptsUciMoves(String move) {
		assertThat(Notation.isUciMove(move)).isTrue();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "e2e", "e2e4 ", "e2-e4", "Nf3", "e7e8k", "i2i4", "e0e1", "e2e4\nquit", "0000" })
	void rejectsOtherText(String move) {
		assertThat(Notation.isUciMove(move)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { Notation.START_FEN, "8/8/8/4k3/8/8/8/4K3 b - - 12 70",
			"rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e6 0 2" })
	void acceptsFens(String fen) {
		assertThat(Notation.isFen(fen)).isTrue();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -",
			"rnbqkbnr/pppppppp/9/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
			"rnbqkbnr/pppppppp/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
			"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR x KQkq - 0 1",
			"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1\nquit" })
	void rejectsBrokenFens(String fen) {
		assertThat(Notation.isFen(fen)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = { "bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/BBQNNRKR w KQkq - 0 1",
			"bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9",
			"b1q1rrkb/pppppppp/3nn3/8/P7/1PPP4/4PPPP/BQNNRKRB w GE - 1 9",
			"qn1rbbkr/ppp2p1p/1n1pp1p1/8/3P4/P6P/1PP1PPPK/QNNRBB1R w hd - 2 9", "8/8/8/4k3/8/8/8/4K3 b - - 12 70",
			"rk2r3/8/8/8/8/8/8/RK2R3 w Bb - 0 1" })
	void acceptsChess960Fens(String fen) {
		assertThat(Notation.isFen(fen, Variant.CHESS960)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9",
			"rk2r3/8/8/8/8/8/8/RK2R3 w Bb - 0 1" })
	void refusesRookFilesInStandardFens(String fen) {
		assertThat(Notation.isFen(fen)).isFalse();
		assertThat(Notation.isFen(fen, null)).isFalse();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "rk2r3/8/8/8/8/8/8/RK2R3 w BEDb - 0 1", "rk2r3/8/8/8/8/8/8/RK2R3 w bB - 0 1",
			"rk2r3/8/8/8/8/8/8/RK2R3 w Xx - 0 1", "rk2r3/8/8/8/8/8/8/RK2R3 w  - 0 1" })
	void rejectsBrokenChess960Fens(String fen) {
		assertThat(Notation.isFen(fen, Variant.CHESS960)).isFalse();
	}
}
