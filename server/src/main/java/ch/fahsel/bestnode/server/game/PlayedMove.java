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
 * @param book whether the move came from an opening book and was played by the server, without a clock (F19)
 */
public record PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs,
		Analysis analysis, long toleranceMs, long creditMs, boolean book) {

	/** A move an engine played, as every move before F19. */
	public PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs, Analysis analysis,
			long toleranceMs, long creditMs) {
		this(uci, san, clockAfterMs, chargedMs, lagCreditMs, analysis, toleranceMs, creditMs, false);
	}

	/** A move from the opening book, played with the mover's clock as it is. */
	static PlayedMove book(String uci, String san, long clockMs) {
		return new PlayedMove(uci, san, clockMs, 0, 0, null, 0, 0, true);
	}

	/** A move without tolerance, as before F12. */
	public PlayedMove(String uci, String san, long clockAfterMs, long chargedMs, long lagCreditMs, Analysis analysis) {
		this(uci, san, clockAfterMs, chargedMs, lagCreditMs, analysis, 0, 0);
	}
}
