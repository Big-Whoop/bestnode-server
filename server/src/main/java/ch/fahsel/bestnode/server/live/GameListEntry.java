package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.GameSummary;

/**
 * A game in the list of {@code GET /api/games}.
 *
 * @param header what the game is
 * @param status whether it is still being played
 * @param moves the number of moves played
 * @param toMove the side to move while the game runs, else {@code null}
 * @param end how it ended, or {@code null} while it runs
 */
public record GameListEntry(GameHeader header, GameStatus status, int moves, Color toMove, GameEnd end) {

	static GameListEntry of(GameSummary summary) {
		return new GameListEntry(summary.header(), GameStatus.FINISHED, summary.moves(), null,
				new GameEnd(summary.result(), summary.termination(), summary.reason(), null, null, summary.endedAt(),
						summary.result() == null ? Boolean.TRUE : null, summary.continuedBy()));
	}
}
