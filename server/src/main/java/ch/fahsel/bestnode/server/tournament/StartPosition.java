package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.game.Opening;

/**
 * Where the games of one position number start (F19): a position, and the opening from the book whose moves are
 * played from it, if any.
 *
 * @param fen the start position
 * @param opening the opening from a book, or {@code null}
 */
record StartPosition(String fen, Opening opening) {
}
