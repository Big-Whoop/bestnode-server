package ch.fahsel.bestnode.protocol;

import java.util.List;
import java.util.UUID;

/**
 * What an engine reports while it searches, parsed from its {@code info} lines and throttled by the client.
 * Every field but the seat may be missing.
 *
 * @param gameId the game
 * @param color the side whose engine searches
 * @param ply the number of moves in the position searched, as in the {@code go} that started the search
 * @param multiPv the line number, from 1
 * @param depth search depth in plies
 * @param selDepth selective depth
 * @param score the evaluation
 * @param nodes nodes searched
 * @param nps nodes per second
 * @param timeMs time searched
 * @param pv the principal variation in UCI notation
 */
public record Info(UUID gameId, Color color, Integer ply, Integer multiPv, Integer depth, Integer selDepth, Score score,
		Long nodes, Long nps, Long timeMs, List<String> pv) implements SeatMessage {

	public Info {
		pv = pv == null ? List.of() : List.copyOf(pv);
	}
}
