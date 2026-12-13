package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.book.BookOpening;
import ch.fahsel.bestnode.server.game.Opening;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.random.RandomGenerator;

/** Which openings of a book a tournament plays (F19, ADR 0031), one per position number. */
final class BookDraw {

	private BookDraw() {
	}

	/**
	 * The numbers of the openings for {@code count} position numbers of a book of {@code size}: in order from the
	 * first line, wrapping around after the last, or drawn at random without a repeat while the book has openings not
	 * drawn yet.
	 */
	static List<Integer> numbers(Openings openings, int size, int count, RandomGenerator random) {
		List<Integer> numbers = new ArrayList<>();
		if (openings.order() != Openings.Order.RANDOM) {
			int start = openings.start() == null ? 1 : openings.start();
			for (int index = 0; index < count; index++) {
				numbers.add((start - 1 + index) % size + 1);
			}
			return numbers;
		}
		while (numbers.size() < count) {
			int wanted = Math.min(count - numbers.size(), size);
			if (2 * wanted <= size) {
				Set<Integer> drawn = new LinkedHashSet<>();
				while (drawn.size() < wanted) {
					drawn.add(random.nextInt(size) + 1);
				}
				numbers.addAll(drawn);
			}
			else {
				List<Integer> all = IntStream.rangeClosed(1, size).boxed().collect(Collectors.toCollection(ArrayList::new));
				Collections.shuffle(all, random);
				numbers.addAll(all.subList(0, wanted));
			}
		}
		return numbers;
	}

	/** Where the games of an opening start: its position, and at most {@code plies} of its moves. */
	static StartPosition start(BookOpening opening, Openings openings, String bookName) {
		List<String> moves = openings.plies() == null ? opening.moves()
				: opening.moves().subList(0, Math.min(openings.plies(), opening.moves().size()));
		return new StartPosition(opening.fen(), new Opening(bookName, opening.number(), opening.name(), moves));
	}
}
