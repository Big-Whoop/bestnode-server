package ch.fahsel.bestnode.server.book;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Variant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.util.function.Tuples;

/** What an upload passes over in a zip (F19). */
class BooksTests {

	@Test
	void passesOverWhatMacOsAddsToAZip() {
		assertThat(Books.junk("__MACOSX/._book.pgn")).isTrue();
		assertThat(Books.junk("folder/.DS_Store")).isTrue();
		assertThat(Books.junk("folder/book.pgn")).isFalse();
		assertThat(Books.junk("book.epd")).isFalse();
	}

	@Test
	void splitsPgnGamesAtTheirTagsButNotInsideAComment() {
		var games = new Books.PgnGames(Variant.STANDARD);
		List<String> lines = List.of("[Opening \"One\"]", "", "1. e4 { a comment", "[%clk 0:01:00] still the comment }",
				"e5 *", "", "[Opening \"Two\"]", "", "1. d4 *");
		List<BookReader.Read> read = new ArrayList<>();
		for (int i = 0; i < lines.size(); i++) {
			read.addAll(games.accept(Tuples.of((long) i, lines.get(i))));
		}
		read.addAll(games.finish());

		assertThat(read).extracting(each -> each.opening().name()).containsExactly("One", "Two");
		assertThat(read.getFirst().opening().moves()).containsExactly("e2e4", "e7e5");
	}
}
