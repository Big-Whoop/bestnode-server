package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveConversionException;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Checks an engine's principal variation against the position and writes it in SAN. */
final class PvLines {

	/** The most moves of a PV that are kept. */
	static final int MAX_LENGTH = 32;

	private PvLines() {
	}

	/**
	 * The line of {@code info} in the position {@code fen}: the PV cut before its first illegal move and after
	 * {@link #MAX_LENGTH} moves; empty when no move is left.
	 */
	static Optional<AnalysisLine> line(String fen, Info info) {
		var board = new Board();
		board.loadFromFen(fen);
		var moves = new MoveList(fen);
		List<String> pv = new ArrayList<>();
		for (String uci : info.pv()) {
			if (pv.size() == MAX_LENGTH || !Notation.isUciMove(uci)) {
				break;
			}
			var move = new Move(uci, board.getSideToMove());
			if (!board.legalMoves().contains(move)) {
				break;
			}
			board.doMove(move);
			moves.add(move);
			pv.add(uci);
		}
		if (pv.isEmpty()) {
			return Optional.empty();
		}
		int rank = info.multiPv() == null ? 1 : info.multiPv();
		return Optional.of(new AnalysisLine(rank, info.depth(), info.selDepth(), info.score(), info.nodes(), info.nps(),
				info.timeMs(), pv, List.of(san(moves))));
	}

	/** One move in SAN, in the position {@code fen}. */
	static String san(String fen, Move move) {
		var list = new MoveList(fen);
		list.add(move);
		return san(list)[0];
	}

	private static String[] san(MoveList moves) {
		try {
			return moves.toSanArray();
		}
		catch (MoveConversionException e) {
			throw new IllegalStateException("chesslib cannot write legal moves as SAN", e);
		}
	}
}
