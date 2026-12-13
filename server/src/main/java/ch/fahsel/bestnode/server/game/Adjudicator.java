package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.IntPredicate;

/**
 * The adjudication rules of F15 (ADR 0027) as a pure function of a game's plies: the arbiter asks after every move,
 * and the web UI repeats the same definitions, checked by the shared cases in {@code adjudication-cases.json}.
 */
public final class Adjudicator {

	/** What a mate score counts as: beyond every centipawn value a rule accepts. */
	static final int MATE = 1_000_000;

	private Adjudicator() {
	}

	/**
	 * One move of the game, as the rules see it.
	 *
	 * @param color the side that moved
	 * @param moveNumber the full-move number of the position before the move
	 * @param score the mover's score at its {@code bestmove} in centipawns from its own view, ±{@link #MATE} for a
	 *        mate, {@code null} without a score
	 * @param quiet whether the move was neither a capture nor a pawn move
	 */
	public record Ply(Color color, int moveNumber, Integer score, boolean quiet) {
	}

	/**
	 * How the rules end a game.
	 *
	 * @param result the result
	 * @param reason the reason, starting with the rule: {@code draw rule}, {@code win rule} or {@code move limit}
	 */
	public record Verdict(Result result, String reason) {
	}

	/** The mover's score of a move as the rules count it, or {@code null} without one. */
	static Integer score(Analysis analysis) {
		if (analysis == null) {
			return null;
		}
		Score score = analysis.best().score();
		if (score == null) {
			return null;
		}
		if (score.mate() != null) {
			return score.mate() > 0 ? MATE : -MATE;
		}
		return score.cp();
	}

	/** Whether the rules end the game after its last ply: the win rule first, then the draw rule, then the limit. */
	public static Optional<Verdict> verdict(Adjudication rules, List<Ply> plies) {
		if (rules == null || plies.isEmpty()) {
			return Optional.empty();
		}
		Ply last = plies.getLast();
		Adjudication.WinRule win = rules.win();
		if (win != null) {
			for (Color loser : List.of(last.color(), last.color().opponent())) {
				if (winHolds(win, plies, loser)) {
					return Optional.of(new Verdict(Result.winner(loser.opponent()), winReason(win, loser)));
				}
			}
		}
		Adjudication.DrawRule draw = rules.draw();
		if (draw != null && last.moveNumber() >= draw.fromMove() && drawHolds(draw, plies)) {
			return Optional.of(new Verdict(Result.DRAW, drawReason(draw)));
		}
		Integer maxMoves = rules.maxMoves();
		if (maxMoves != null && last.color() == Color.BLACK && last.moveNumber() >= maxMoves) {
			return Optional.of(new Verdict(Result.DRAW, "move limit: " + maxMoves + " moves"));
		}
		return Optional.empty();
	}

	private static boolean winHolds(Adjudication.WinRule win, List<Ply> plies, Color loser) {
		return lastOf(plies, loser, win.moves(), score -> score <= -win.atLeastCp())
				&& (!win.bothAgree() || lastOf(plies, loser.opponent(), win.moves(), score -> score >= win.atLeastCp()));
	}

	/** Whether the last {@code count} plies of {@code color} all have a score that passes {@code test}. */
	private static boolean lastOf(List<Ply> plies, Color color, int count, IntPredicate test) {
		int found = 0;
		for (int i = plies.size() - 1; i >= 0 && found < count; i--) {
			Ply ply = plies.get(i);
			if (ply.color() != color) {
				continue;
			}
			if (ply.score() == null || !test.test(ply.score())) {
				return false;
			}
			found++;
		}
		return found == count;
	}

	private static boolean drawHolds(Adjudication.DrawRule draw, List<Ply> plies) {
		int count = 2 * draw.moves();
		if (plies.size() < count) {
			return false;
		}
		return plies.subList(plies.size() - count, plies.size())
			.stream()
			.allMatch(ply -> ply.score() != null && Math.abs(ply.score()) <= draw.withinCp()
					&& (!draw.quietOnly() || ply.quiet()));
	}

	private static String drawReason(Adjudication.DrawRule draw) {
		return "draw rule: both engines within ±" + pawns(draw.withinCp()) + " for " + moves(draw.moves())
				+ (draw.quietOnly() ? ", without captures or pawn moves" : "");
	}

	private static String winReason(Adjudication.WinRule win, Color loser) {
		return "win rule: " + name(loser) + "'s engine at −" + pawns(win.atLeastCp()) + " or worse for "
				+ moves(win.moves())
				+ (win.bothAgree() ? ", " + name(loser.opponent()) + "'s at +" + pawns(win.atLeastCp()) + " or better" : "");
	}

	private static String name(Color color) {
		return color.name().toLowerCase(Locale.ROOT);
	}

	private static String moves(int count) {
		return count == 1 ? "1 move" : count + " moves";
	}

	/** Centipawns as pawns with two decimals, as the web UI shows scores. */
	static String pawns(int cp) {
		return String.format(Locale.ROOT, "%.2f", cp / 100.0);
	}
}
