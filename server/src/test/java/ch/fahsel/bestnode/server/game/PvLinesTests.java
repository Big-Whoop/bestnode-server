package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Score;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PvLinesTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000003");

	@Test
	void keepsTheValuesAndWritesThePvInSan() {
		var info = info(Notation.START_FEN, 2, List.of("e2e4", "e7e5", "g1f3"));

		assertThat(PvLines.line(Notation.START_FEN, info)).contains(new AnalysisLine(2, 18, 25, new Score(31, null,
				null), 5_000L, 1_000L, 5L, List.of("e2e4", "e7e5", "g1f3"), List.of("e4", "e5", "Nf3")));
	}

	@Test
	void cutsThePvBeforeItsFirstIllegalOrMalformedMove() {
		assertThat(PvLines.line(Notation.START_FEN, info(Notation.START_FEN, 1, List.of("e2e4", "e2e4", "e7e5"))))
			.get()
			.extracting(AnalysisLine::pv)
			.isEqualTo(List.of("e2e4"));
		assertThat(PvLines.line(Notation.START_FEN, info(Notation.START_FEN, 1, List.of("d2d4", "quit"))))
			.get()
			.extracting(AnalysisLine::san)
			.isEqualTo(List.of("d4"));
	}

	@Test
	void dropsALineWithoutALegalMove() {
		assertThat(PvLines.line(Notation.START_FEN, info(Notation.START_FEN, 1, List.of("e7e5")))).isEmpty();
		assertThat(PvLines.line(Notation.START_FEN, info(Notation.START_FEN, 1, List.of()))).isEmpty();
	}

	@Test
	void keepsAtMostTheMaximumLength() {
		var shuffle = new java.util.ArrayList<String>();
		for (int i = 0; i < 20; i++) {
			shuffle.addAll(List.of("g1f3", "g8f6", "f3g1", "f6g8"));
		}

		assertThat(PvLines.line(Notation.START_FEN, info(Notation.START_FEN, 1, shuffle)).get().pv())
			.hasSize(PvLines.MAX_LENGTH)
			.isEqualTo(shuffle.subList(0, PvLines.MAX_LENGTH));
		assertThat(Collections.frequency(shuffle, "g1f3")).isEqualTo(20);
	}

	@ParameterizedTest(name = "{1} in {0} is {2}")
	@CsvSource(delimiter = '|', value = {
			"r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1 | e1g1 | O-O", //
			"r3k2r/8/8/8/8/8/8/R3K2R b KQkq - 0 1 | e8c8 | O-O-O", //
			"4k3/1P6/8/8/8/8/8/4K3 w - - 0 1 | b7b8q | b8=Q+", //
			"4k3/8/8/8/8/8/1p6/R3K3 b - - 0 1 | b2a1n | bxa1=N", //
			"4k3/8/8/3p4/4P3/8/8/4K3 w - - 0 1 | e4d5 | exd5", //
			"4k3/8/8/8/8/8/4K3/R6R w - - 0 1 | a1d1 | Rad1", //
			"4k3/8/8/8/8/8/4K3/R6R w - - 0 1 | h1f1 | Rhf1", //
			"7k/8/5K2/8/8/8/8/6Q1 w - - 0 1 | g1g7 | Qg7#", //
			"k7/8/1K6/8/8/8/8/7R w - - 0 1 | h1h8 | Rh8#" })
	void writesSan(String fen, String uci, String san) {
		assertThat(PvLines.line(fen, info(fen, 1, List.of(uci))).get().san()).containsExactly(san);
	}

	private static Info info(String fen, int rank, List<String> pv) {
		return new Info(GAME, Color.WHITE, 0, rank, 18, 25, new Score(31, null, null), 5_000L, 1_000L, 5L, pv);
	}
}
