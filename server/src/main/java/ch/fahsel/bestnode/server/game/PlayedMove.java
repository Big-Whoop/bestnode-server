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
 * @param toleranceMs what the mover paid from its tolerance budget for being late (F12)
 * @param creditMs what the opponent's clock gained for the mover being late, net of what the mover gave back from
 *        the opponent's last credit (F12)
 */
public record PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs,
		Analysis analysis, long toleranceMs, long creditMs) {

	/** A move without tolerance, as before F12. */
	public PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs, Analysis analysis) {
		this(uci, san, clockAfterMs, chargedMs, lagCreditMs, analysis, 0, 0);
	}
}
