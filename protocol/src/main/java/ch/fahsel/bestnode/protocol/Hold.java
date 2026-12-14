package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The game is paused by an admin (since 0.14, F24): the client keeps this seat and its engine, stops pondering and
 * waits without a timeout, also across a lost connection or a server restart, until {@code go}, {@code end} or
 * {@code assign} again. It answers nothing. A client older than 0.14 gets {@code stop} instead.
 *
 * @param gameId the game
 * @param color the side
 */
public record Hold(UUID gameId, Color color) implements SeatMessage {

	/** The protocol minor version that brought {@code hold}. */
	public static final int SINCE_MINOR = 14;
}
