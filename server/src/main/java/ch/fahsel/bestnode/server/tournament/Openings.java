package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Where a tournament's openings come from (F19): a book, the order its openings are taken in, and how many moves of
 * a line are played.
 *
 * @param book the book's id
 * @param bookName the book's name when the settings were saved; set by the server
 * @param order in order from {@code start}, or drawn at random when the tournament starts
 * @param start the first opening in order, from 1; {@code null} for a random order
 * @param plies the most book moves of a line that are played, 1 to 100, or {@code null} for the whole line
 */
public record Openings(UUID book, String bookName, Order order, Integer start, Integer plies) {

	static final int MAX_PLIES = 100;

	/** The openings with the order and, in order, the first opening set. */
	Openings withDefaults() {
		Order taken = order == null ? Order.SEQUENTIAL : order;
		return new Openings(book, bookName, taken, start == null && taken == Order.SEQUENTIAL ? Integer.valueOf(1) : start,
				plies);
	}

	/** The same openings, naming the book as it is called now. */
	Openings named(String name) {
		return new Openings(book, name, order, start, plies);
	}

	/** How openings are taken from the book. */
	public enum Order {

		/** One after the other, from {@link #start()}, wrapping around after the last. */
		@JsonProperty("sequential")
		SEQUENTIAL,

		/** Drawn when the tournament starts, without a repeat while the book has openings not drawn yet. */
		@JsonProperty("random")
		RANDOM
	}
}
