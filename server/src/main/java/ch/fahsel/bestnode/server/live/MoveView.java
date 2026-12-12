package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.PlayedMove;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A move as spectators see it, in a game's move list and as the {@code move} event.
 *
 * @param ply the number of moves played, this one included
 * @param color the side that moved
 * @param uci the move in UCI notation
 * @param san the move in SAN
 * @param fen the position after the move; only in the {@code move} event
 * @param thinkMs the time charged for the move
 * @param clockMs the mover's remaining time after the move, increment included
 * @param lagCreditMs the part of the measured time credited for the network
 * @param analysis the mover's analysis when it played, or {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MoveView(int ply, Color color, String uci, String san, String fen, long thinkMs, long clockMs,
		long lagCreditMs, Analysis analysis) {

	static MoveView of(int ply, Color color, PlayedMove move, String fen) {
		return new MoveView(ply, color, move.uci(), move.san(), fen, move.chargedMs(), move.clockAfterMs(),
				move.lagCreditMs(), move.analysis());
	}

	/** The same move without the position, as the move list holds it. */
	MoveView withoutFen() {
		return new MoveView(ply, color, uci, san, null, thinkMs, clockMs, lagCreditMs, analysis);
	}
}
