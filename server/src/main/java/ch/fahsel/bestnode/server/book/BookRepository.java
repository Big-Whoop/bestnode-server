package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.protocol.Variant;
import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Stores opening books and their openings in PostgreSQL over R2DBC (F19). */
@Component
class BookRepository {

	private static final String BOOK_COLUMNS = """
			id, owner_id, owner, name, format, variant, shared, openings, skipped, uploaded_at
			""";

	/** How many consecutive openings of a book one row of {@code book_chunk} holds. */
	static final int CHUNK = 1000;

	/** The openings of a book's chunks, one row each, to be completed by a condition on the chunks. */
	private static final String UNNESTED = """
			select cast(chunk.first + opening.i - 1 as integer) as number, opening.start_fen, opening.moves, opening.name
			from book_chunk as chunk,
			    unnest(chunk.fens, chunk.moves, chunk.names) with ordinality as opening (start_fen, moves, name, i)
			""";

	private final DatabaseClient database;

	BookRepository(DatabaseClient database) {
		this.database = database;
	}

	/** Writes a new book, before its openings; its counts are set by {@link #counted}. */
	Mono<Void> insert(Book book) {
		var spec = database.sql("""
				insert into opening_book (id, owner_id, owner, name, format, variant, shared, openings, skipped, uploaded_at)
				values (:id, :ownerId, :owner, :name, :format, :variant, :shared, :openings, :skipped, :uploadedAt)
				""")
			.bind("id", book.id())
			.bind("owner", book.owner())
			.bind("name", book.name())
			.bind("format", book.format().value())
			.bind("variant", book.variant().value())
			.bind("shared", book.shared())
			.bind("openings", book.openings())
			.bind("skipped", book.skipped())
			.bind("uploadedAt", book.uploadedAt());
		spec = book.ownerId() == null ? spec.bindNull("ownerId", UUID.class) : spec.bind("ownerId", book.ownerId());
		return spec.then();
	}

	/**
	 * Writes a chunk of a book's openings in one statement: up to {@link #CHUNK} consecutive openings, the first of
	 * them numbered 1 more than a multiple of {@link #CHUNK}.
	 */
	Mono<Void> insert(UUID bookId, List<BookOpening> openings) {
		if (openings.isEmpty()) {
			return Mono.empty();
		}
		return database.sql("""
				insert into book_chunk (book_id, first, fens, moves, names)
				values (:bookId, :first, :fens, :moves, :names)
				""")
			.bind("bookId", bookId)
			.bind("first", openings.getFirst().number())
			.bind("fens", openings.stream().map(BookOpening::fen).toArray(String[]::new))
			.bind("moves", openings.stream().map(opening -> String.join(" ", opening.moves())).toArray(String[]::new))
			.bind("names", openings.stream().map(BookOpening::name).toArray(String[]::new))
			.then();
	}

	/** Sets how many openings a book has and how many lines were skipped. */
	Mono<Void> counted(UUID id, int openings, int skipped) {
		return database.sql("update opening_book set openings = :openings, skipped = :skipped where id = :id")
			.bind("openings", openings)
			.bind("skipped", skipped)
			.bind("id", id)
			.then();
	}

	/** How many books a user has; the books of yolo mode count together. */
	Mono<Long> count(UUID ownerId) {
		return (ownerId == null ? database.sql("select count(*) as books from opening_book where owner_id is null")
				: database.sql("select count(*) as books from opening_book where owner_id = :ownerId").bind("ownerId", ownerId))
			.map(row -> row.get("books", Long.class))
			.one();
	}

	/** Every book, by name. */
	Flux<Book> all() {
		return database.sql("select " + BOOK_COLUMNS + " from opening_book order by lower(name), uploaded_at")
			.map(BookRepository::bookOf)
			.all();
	}

	/** The books a user owns and the shared ones, by name. */
	Flux<Book> choosable(UUID userId) {
		return database
			.sql("select " + BOOK_COLUMNS
					+ " from opening_book where owner_id = :userId or shared order by lower(name), uploaded_at")
			.bind("userId", userId)
			.map(BookRepository::bookOf)
			.all();
	}

	Mono<Book> book(UUID id) {
		return database.sql("select " + BOOK_COLUMNS + " from opening_book where id = :id")
			.bind("id", id)
			.map(BookRepository::bookOf)
			.one();
	}

	/** Up to {@code limit} openings from number {@code from} on. */
	Flux<BookOpening> openings(UUID bookId, int from, int limit) {
		return database.sql("select number, start_fen, moves, name from (" + UNNESTED + """
				    where book_id = :bookId and first > cast(:from as bigint) - %d and first < cast(:from as bigint) + :limit
				) as opening
				where number >= :from order by number limit :limit
				""".formatted(CHUNK))
			.bind("bookId", bookId)
			.bind("from", from)
			.bind("limit", limit)
			.map(BookRepository::openingOf)
			.all();
	}

	/** The openings with these numbers, in any order. */
	Flux<BookOpening> openings(UUID bookId, Collection<Integer> numbers) {
		return database.sql("select number, start_fen, moves, name from (" + UNNESTED + """
				    where book_id = :bookId and first = any(:firsts)
				) as opening
				where number = any(:numbers)
				""")
			.bind("bookId", bookId)
			.bind("firsts", numbers.stream().map(BookRepository::chunkOf).distinct().toArray(Integer[]::new))
			.bind("numbers", numbers.toArray(Integer[]::new))
			.map(BookRepository::openingOf)
			.all();
	}

	/** The number of the first opening of the chunk that holds the opening with this number. */
	static int chunkOf(int number) {
		return (number - 1) / CHUNK * CHUNK + 1;
	}

	Mono<Void> rename(UUID id, String name) {
		return database.sql("update opening_book set name = :name where id = :id")
			.bind("name", name)
			.bind("id", id)
			.then();
	}

	Mono<Void> share(UUID id, boolean shared) {
		return database.sql("update opening_book set shared = :shared where id = :id")
			.bind("shared", shared)
			.bind("id", id)
			.then();
	}

	/** The books a user owns (F42). */
	Flux<Book> ownedBy(UUID ownerId) {
		return database.sql("select " + BOOK_COLUMNS + " from opening_book where owner_id = :owner order by uploaded_at")
			.bind("owner", ownerId)
			.map(BookRepository::bookOf)
			.all();
	}

	/** Takes a book's owner away (F42): the admins manage it from now on. */
	Mono<Void> disown(UUID id) {
		return database.sql("update opening_book set owner_id = null where id = :id").bind("id", id).then();
	}

	/** Deletes a book with its openings. */
	Mono<Void> delete(UUID id) {
		return database.sql("delete from opening_book where id = :id").bind("id", id).then();
	}

	private static Book bookOf(Readable row) {
		return new Book(row.get("id", UUID.class), row.get("owner_id", UUID.class), row.get("owner", String.class),
				row.get("name", String.class), BookFormat.of(row.get("format", String.class)).orElseThrow(),
				Variant.of(row.get("variant", String.class)).orElseThrow(), Boolean.TRUE.equals(row.get("shared", Boolean.class)),
				row.get("openings", Integer.class), row.get("skipped", Integer.class), row.get("uploaded_at", Instant.class));
	}

	private static BookOpening openingOf(Readable row) {
		String moves = row.get("moves", String.class);
		return new BookOpening(row.get("number", Integer.class), row.get("start_fen", String.class),
				moves == null || moves.isBlank() ? List.of() : Arrays.asList(moves.split(" ")), row.get("name", String.class));
	}
}
