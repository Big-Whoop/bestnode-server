package ch.fahsel.bestnode.server.book;

import java.util.List;

/**
 * One opening of a book (F19).
 *
 * @param number its number in the book, from 1
 * @param fen the position it starts from
 * @param moves the moves from there, in UCI notation; none for a position from an EPD book
 * @param name its name, or {@code null}
 */
public record BookOpening(int number, String fen, List<String> moves, String name) {

	public BookOpening {
		moves = moves == null ? List.of() : List.copyOf(moves);
	}
}
