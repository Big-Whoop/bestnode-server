package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;

/**
 * Where an interrupted game stopped (F06): the position and both clocks before the half-move that was interrupted,
 * from which a replacement game continues.
 *
 * @param fen the position before the interrupted half-move
 * @param whiteMs white's clock then
 * @param blackMs black's clock then
 * @param by the side whose client interrupted the game by not coming back in time, or {@code null} when the
 *        server did
 * @param whiteClockMoves the clock moves white had played then, in the game and the parts it continued (F35), so
 *        that the replacement game's stages go on; {@code null} where they were not known
 * @param blackClockMoves black's likewise
 */
public record Interruption(String fen, long whiteMs, long blackMs, Color by, Integer whiteClockMoves,
		Integer blackClockMoves) {

	/** An interruption without the clock moves, as before F35. */
	public Interruption(String fen, long whiteMs, long blackMs, Color by) {
		this(fen, whiteMs, blackMs, by, null, null);
	}

	/** Whether the server interrupted the game, so that it continues without a resume. */
	public boolean byServer() {
		return by == null;
	}
}
