package ch.fahsel.bestnode.protocol;

/**
 * The clock of a game, the same for both sides.
 *
 * @param initialMs each side's time at the start
 * @param incrementMs added after each of a side's moves
 */
public record TimeControl(long initialMs, long incrementMs) {
}
