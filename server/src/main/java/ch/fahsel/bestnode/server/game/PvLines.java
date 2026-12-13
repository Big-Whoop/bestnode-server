package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Variant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Checks an engine's principal variation against the position and writes it in SAN. */
final class PvLines {

	/** The most moves of a PV that are kept. */
	static final int MAX_LENGTH = 32;

	private PvLines() {
	}

	/** The line of {@code info} in the standard position {@code fen}; see {@link #line(Position, Info)}. */
	static Optional<AnalysisLine> line(String fen, Info info) {
		return line(Position.of(fen, Variant.STANDARD), info);
	}

	/**
	 * The line of {@code info} in {@code position}, which is left as it is: the PV cut before its first illegal
	 * move and after {@link #MAX_LENGTH} moves; empty when no move is left.
	 */
	static Optional<AnalysisLine> line(Position position, Info info) {
		var board = position.copy();
		List<String> pv = new ArrayList<>();
		List<String> san = new ArrayList<>();
		for (String uci : info.pv()) {
			if (pv.size() == MAX_LENGTH || !board.isLegal(uci)) {
				break;
			}
			san.add(board.san(uci));
			board.play(uci);
			pv.add(uci);
		}
		if (pv.isEmpty()) {
			return Optional.empty();
		}
		int rank = info.multiPv() == null ? 1 : info.multiPv();
		return Optional.of(new AnalysisLine(rank, info.depth(), info.selDepth(), info.score(), info.nodes(), info.nps(),
				info.timeMs(), pv, san));
	}
}
