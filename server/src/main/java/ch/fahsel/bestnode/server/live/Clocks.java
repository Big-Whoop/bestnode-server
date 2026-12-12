package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Color;
import java.time.Instant;

/**
 * Both clocks at one moment, as the {@code clocks} event and in a snapshot.
 *
 * @param whiteMs white's remaining time
 * @param blackMs black's remaining time
 * @param running the side whose clock runs, or {@code null}
 * @param serverTime when the server sent it; for debugging, browsers count from receipt
 * @param whiteBudgetMs white's tolerance budget left (F12), or {@code null} for a stored game
 * @param blackBudgetMs black's tolerance budget left, or {@code null}
 */
public record Clocks(long whiteMs, long blackMs, Color running, Instant serverTime, Long whiteBudgetMs,
		Long blackBudgetMs) {

	/** Clocks without budgets, as of a stored game. */
	public Clocks(long whiteMs, long blackMs, Color running, Instant serverTime) {
		this(whiteMs, blackMs, running, serverTime, null, null);
	}
}
