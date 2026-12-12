package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import java.util.List;

/**
 * An engine's analysis of one position: its lines by rank.
 *
 * @param ply the number of moves played before the position
 * @param color the side to move, whose engine searches
 * @param lines the lines, ordered by rank
 */
public record Analysis(int ply, Color color, List<AnalysisLine> lines) {

	public Analysis {
		lines = List.copyOf(lines);
	}

	/** The best line, rank 1 if present, else the lowest rank. */
	public AnalysisLine best() {
		return lines.getFirst();
	}
}
