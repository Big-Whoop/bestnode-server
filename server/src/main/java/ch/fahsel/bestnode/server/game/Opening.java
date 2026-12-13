package ch.fahsel.bestnode.server.game;

import java.util.List;

/**
 * The opening a game starts with, from an opening book (F19): the book's line, its name, and the book moves the
 * arbiter plays from the start position before the engines move.
 *
 * @param book the book's name when the tournament started
 * @param number the line's number in the book, from 1
 * @param name the opening's name, or {@code null}
 * @param moves the book moves in UCI notation, possibly none (a position from an EPD book)
 */
public record Opening(String book, int number, String name, List<String> moves) {

	public Opening {
		moves = moves == null ? List.of() : List.copyOf(moves);
	}
}
