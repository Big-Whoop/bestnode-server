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
}
