package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;

/**
 * A stored game without its moves.
 *
 * @param header what the game was
 * @param result the result
 * @param termination how it ended
 * @param endedAt when it ended
 * @param moves the number of moves played
 */
public record GameSummary(GameHeader header, Result result, Termination termination, Instant endedAt, int moves) {
}
