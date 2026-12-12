package ch.fahsel.bestnode.server.game;

/**
 * A move as the arbiter accepted it.
 *
 * @param uci the move in UCI notation
 * @param clockAfterMs the mover's remaining time after the move, increment included
 * @param chargedMs the time taken from the mover's clock
 * @param lagCreditMs the part of the measured time credited for the network
 */
public record PlayedMove(String uci, long clockAfterMs, long chargedMs, long lagCreditMs) {
}
