package ch.fahsel.bestnode.server.game;

import java.time.Instant;

/**
 * A stretch in which a game was held by an admin's pause (F24): no clock ran.
 *
 * @param ply the number of moves played when the game was held; 0 before the first move
 * @param from when it was held
 * @param to when it went on
 */
public record GamePause(int ply, Instant from, Instant to) {
}
