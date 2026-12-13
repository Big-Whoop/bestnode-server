package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.server.tablebase.Wdl;
import java.util.Locale;
import java.util.Optional;

/**
 * The tablebase rule of F16 (ADR 0028) as a pure function of the tables' value of a position: whether it ends the
 * game, and how. With the 50-move rule observed, a win or loss counts only at a halfmove clock of 0, the one moment
 * at which a WDL value is exact under the rule; draws count at any clock, since a running clock only turns wins
 * into draws.
 */
public final class TablebaseAdjudicator {

	private TablebaseAdjudicator() {
	}

	/**
	 * The verdict for a position, if the rule ends the game there.
	 *
	 * @param rule the tournament's rule
	 * @param wdl the tables' value for the side to move
	 * @param halfMoveClock the position's 50-move counter, in plies
	 * @param toMove the side to move
	 * @param material the material, White's first, such as {@code KRPvKR}
	 */
	public static Optional<Adjudicator.Verdict> verdict(Adjudication.TablebaseRule rule, Wdl wdl, int halfMoveClock,
			Color toMove, String material) {
		String prefix = "tablebase: " + material + ", ";
		Adjudicator.Verdict verdict = switch (wdl) {
			case WIN -> halfMoveClock == 0 || rule.ignore50()
					? new Adjudicator.Verdict(Result.winner(toMove), prefix + "win for " + name(toMove)) : null;
			case LOSS -> halfMoveClock == 0 || rule.ignore50()
					? new Adjudicator.Verdict(Result.winner(toMove.opponent()), prefix + "win for " + name(toMove.opponent()))
					: null;
			case CURSED_WIN -> rule.ignore50()
					? new Adjudicator.Verdict(Result.winner(toMove),
							prefix + "win for " + name(toMove) + ", 50-move rule ignored")
					: new Adjudicator.Verdict(Result.DRAW, prefix + "draw, cursed win for " + name(toMove));
			case BLESSED_LOSS -> rule.ignore50()
					? new Adjudicator.Verdict(Result.winner(toMove.opponent()),
							prefix + "win for " + name(toMove.opponent()) + ", 50-move rule ignored")
					: new Adjudicator.Verdict(Result.DRAW, prefix + "draw, cursed win for " + name(toMove.opponent()));
			case DRAW -> new Adjudicator.Verdict(Result.DRAW, prefix + "draw");
		};
		if (verdict == null) {
			return Optional.empty();
		}
		boolean draw = verdict.result() == Result.DRAW;
		Adjudication.Results results = rule.results() == null ? Adjudication.Results.ALL : rule.results();
		if (draw && results == Adjudication.Results.DECISIVE || !draw && results == Adjudication.Results.DRAWS) {
			return Optional.empty();
		}
		return Optional.of(verdict);
	}

	private static String name(Color color) {
		return color.name().toLowerCase(Locale.ROOT);
	}
}
