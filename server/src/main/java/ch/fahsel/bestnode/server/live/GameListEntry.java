package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.GameSummary;
import ch.fahsel.bestnode.server.game.MachineLoad;

/**
 * A game in the list of {@code GET /api/games}.
 *
 * @param header what the game is
 * @param status whether it is still being played
 * @param moves the number of moves played
 * @param toMove the side to move while the game runs, else {@code null}
 * @param end how it ended, or {@code null} while it runs
 * @param load the most engines that searched at once on each side's machine so far (F20)
 */
public record GameListEntry(GameHeader header, GameStatus status, int moves, Color toMove, GameEnd end,
		MachineLoad load) {

	public GameListEntry {
		load = load == null ? MachineLoad.UNKNOWN : load;
	}

	public GameListEntry(GameHeader header, GameStatus status, int moves, Color toMove, GameEnd end) {
		this(header, status, moves, toMove, end, null);
	}

	static GameListEntry of(GameSummary summary) {
		return new GameListEntry(summary.header(), GameStatus.FINISHED, summary.moves(), null,
				new GameEnd(summary.result(), summary.termination(), summary.reason(), null, null, summary.endedAt(),
						summary.result() == null ? Boolean.TRUE : null, summary.continuedBy()),
				summary.load());
	}
}
