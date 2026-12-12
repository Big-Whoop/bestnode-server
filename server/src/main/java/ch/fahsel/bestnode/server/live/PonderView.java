package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.Analysis;

/**
 * What the side that just moved finds while it ponders: the {@code ponder} event and part of a snapshot.
 * Shown, but neither drawn as arrows nor stored.
 *
 * @param color the pondering side
 * @param move the move it ponders on, in UCI notation
 * @param san the same move in SAN
 * @param analysis its analysis of the position after that move
 */
public record PonderView(Color color, String move, String san, Analysis analysis) {
}
