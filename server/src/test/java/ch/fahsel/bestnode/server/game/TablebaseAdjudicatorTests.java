package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.server.game.Adjudication.Results;
import ch.fahsel.bestnode.server.game.Adjudication.TablebaseRule;
import ch.fahsel.bestnode.server.tablebase.Wdl;
import org.junit.jupiter.api.Test;

/** The verdicts of the tablebase rule (F16): the table of the spec, for the side to move. */
class TablebaseAdjudicatorTests {

	private static final TablebaseRule OBSERVED = new TablebaseRule(6, Results.ALL, false);

	private static final TablebaseRule IGNORED = new TablebaseRule(6, Results.ALL, true);

	@Test
	void withThe50MoveRuleObservedWinsAndLossesCountOnlyAtACounterOf0() {
		assertThat(verdict(OBSERVED, Wdl.WIN, 0, Color.BLACK).result()).isEqualTo(Result.BLACK_WINS);
		assertThat(verdict(OBSERVED, Wdl.WIN, 0, Color.BLACK).reason()).isEqualTo("tablebase: KRPvKR, win for black");
		assertThat(TablebaseAdjudicator.verdict(OBSERVED, Wdl.WIN, 1, Color.BLACK, "KRPvKR")).isEmpty();
		assertThat(verdict(OBSERVED, Wdl.LOSS, 0, Color.BLACK).result()).isEqualTo(Result.WHITE_WINS);
		assertThat(TablebaseAdjudicator.verdict(OBSERVED, Wdl.LOSS, 7, Color.BLACK, "KRPvKR")).isEmpty();
	}

	@Test
	void withThe50MoveRuleObservedCursedWinsAndBlessedLossesAreDraws() {
		assertThat(verdict(OBSERVED, Wdl.CURSED_WIN, 12, Color.WHITE).result()).isEqualTo(Result.DRAW);
		assertThat(verdict(OBSERVED, Wdl.CURSED_WIN, 12, Color.WHITE).reason())
			.isEqualTo("tablebase: KRPvKR, draw, cursed win for white");
		assertThat(verdict(OBSERVED, Wdl.BLESSED_LOSS, 0, Color.BLACK).reason())
			.isEqualTo("tablebase: KRPvKR, draw, cursed win for white");
		assertThat(verdict(OBSERVED, Wdl.DRAW, 40, Color.WHITE).reason()).isEqualTo("tablebase: KRPvKR, draw");
	}

	@Test
	void withThe50MoveRuleIgnoredEveryWinCounts() {
		assertThat(verdict(IGNORED, Wdl.WIN, 9, Color.WHITE).result()).isEqualTo(Result.WHITE_WINS);
		assertThat(verdict(IGNORED, Wdl.CURSED_WIN, 9, Color.WHITE).reason())
			.isEqualTo("tablebase: KRPvKR, win for white, 50-move rule ignored");
		assertThat(verdict(IGNORED, Wdl.BLESSED_LOSS, 9, Color.WHITE).result()).isEqualTo(Result.BLACK_WINS);
		assertThat(verdict(IGNORED, Wdl.DRAW, 9, Color.WHITE).result()).isEqualTo(Result.DRAW);
	}

	@Test
	void theResultsFilterTheVerdicts() {
		var decisive = new TablebaseRule(6, Results.DECISIVE, false);
		var draws = new TablebaseRule(6, Results.DRAWS, false);
		assertThat(TablebaseAdjudicator.verdict(decisive, Wdl.DRAW, 0, Color.WHITE, "KRvKR")).isEmpty();
		assertThat(TablebaseAdjudicator.verdict(decisive, Wdl.CURSED_WIN, 0, Color.WHITE, "KRvKR")).isEmpty();
		assertThat(TablebaseAdjudicator.verdict(decisive, Wdl.WIN, 0, Color.WHITE, "KRvKR")).isPresent();
		assertThat(TablebaseAdjudicator.verdict(draws, Wdl.WIN, 0, Color.WHITE, "KRvKR")).isEmpty();
		assertThat(TablebaseAdjudicator.verdict(draws, Wdl.DRAW, 0, Color.WHITE, "KRvKR")).isPresent();
	}

	@Test
	void resultsDefaultToAll() {
		assertThat(new TablebaseRule(5, null, null).results()).isEqualTo(Results.ALL);
		assertThat(new TablebaseRule(5, null, null).ignore50()).isFalse();
	}

	private static Adjudicator.Verdict verdict(TablebaseRule rule, Wdl wdl, int clock, Color toMove) {
		return TablebaseAdjudicator.verdict(rule, wdl, clock, toMove, "KRPvKR").orElseThrow();
	}
}
