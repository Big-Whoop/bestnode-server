package ch.fahsel.bestnode.server.game;

/**
 * A move as the arbiter accepted it.
 *
 * @param uci the move in UCI notation
 * @param san the move in SAN
 * @param clockAfterMs the mover's remaining time after the move, increment included
 * @param chargedMs the time taken from the mover's clock
 * @param lagCreditMs the part of the measured time credited for the network
 * @param analysis the mover's analysis of the position when it played, or {@code null}
 */
public record PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs,
		Analysis analysis) {
}
