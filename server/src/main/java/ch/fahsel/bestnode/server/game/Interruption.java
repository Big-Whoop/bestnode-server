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
 */
public record Interruption(String fen, long whiteMs, long blackMs, Color by) {

	/** Whether the server interrupted the game, so that it continues without a resume. */
	public boolean byServer() {
		return by == null;
	}
}
