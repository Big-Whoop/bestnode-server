package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Score;
import java.util.List;

/**
 * One line of an engine's analysis, checked against the position it belongs to.
 *
 * @param rank the {@code multipv} number, from 1
 * @param depth search depth, or {@code null}
 * @param selDepth selective depth, or {@code null}
 * @param score the evaluation from the view of the side to move, or {@code null}
 * @param nodes nodes searched, or {@code null}
 * @param nps nodes per second, or {@code null}
 * @param timeMs time searched, or {@code null}
 * @param pv the legal part of the principal variation in UCI notation, never empty
 * @param san the same moves in SAN
 */
public record AnalysisLine(int rank, Integer depth, Integer selDepth, Score score, Long nodes, Long nps, Long timeMs,
		List<String> pv, List<String> san) {

	public AnalysisLine {
		pv = List.copyOf(pv);
		san = List.copyOf(san);
	}
}
