package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.GameHeader;
import java.util.List;

/**
 * A game with everything a spectator needs: {@code GET /api/games/{id}} and the {@code snapshot} event.
 *
 * @param header what the game is
 * @param status whether it is still being played
 * @param moves the moves so far, with their analysis
 * @param clocks the clocks now
 * @param analysis the side to move's live analysis, or {@code null}
 * @param ponder the other side's analysis while it ponders, or {@code null}
 * @param end how it ended, or {@code null} while it runs
 */
public record GameView(GameHeader header, GameStatus status, List<MoveView> moves, Clocks clocks, Analysis analysis,
		PonderView ponder, GameEnd end) {

	public GameView {
		moves = List.copyOf(moves);
	}
}
