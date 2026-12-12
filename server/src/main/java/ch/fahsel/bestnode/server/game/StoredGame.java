package ch.fahsel.bestnode.server.game;

import java.util.List;

/**
 * A stored game with its moves and their analysis.
 *
 * @param summary the game without its moves
 * @param moves the moves, from the first
 */
public record StoredGame(GameSummary summary, List<PlayedMove> moves) {

	public StoredGame {
		moves = List.copyOf(moves);
	}
}
