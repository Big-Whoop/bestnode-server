package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.UserBooks;
import ch.fahsel.bestnode.server.game.Position;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ResolvableType;
import org.springframework.core.codec.StringDecoder;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SynchronousSink;
import reactor.util.function.Tuple2;

/**
 * Opening books (F19, ADR 0031): uploads read line by line into numbered openings, the books a user may see and
 * choose, and the openings a tournament takes from one.
 */
@Component
public class Books implements UserBooks {

	private static final Logger LOG = LoggerFactory.getLogger(Books.class);

	/** The most openings one page of a book's preview has. */
	static final int MAX_PAGE = 200;

	static final int MAX_NAME = 80;

	/** The longest line a book may have. */
	private static final int MAX_LINE = 64 * 1024;

	private final BookRepository repository;

	private final BookProperties properties;

	private final BlockingEdge edge;

	private final TransactionalOperator transaction;

	private final BookUse use;

	Books(BookRepository repository, BookProperties properties, BlockingEdge edge, ReactiveTransactionManager transactions,
			BookUse use) {
		this.repository = repository;
		this.properties = properties;
		this.edge = edge;
		this.transaction = TransactionalOperator.create(transactions);
		this.use = use;
	}

	@Override
	public Mono<BookCounts> books(UUID userId) {
		return use.unstartedUses().flatMap(uses -> repository.ownedBy(userId)
			.collectList()
			.map(owned -> {
				int kept = (int) owned.stream().filter(book -> kept(book, uses)).count();
				return new BookCounts(owned.size() - kept, kept);
			}));
	}

	@Override
	public Mono<BookCounts> release(UUID userId) {
		return use.unstartedUses().flatMap(uses -> repository.ownedBy(userId)
			.concatMap(book -> kept(book, uses) ? repository.disown(book.id()).thenReturn(false)
					: repository.delete(book.id()).thenReturn(true))
			.collectList()
			.map(deleted -> {
				int count = (int) deleted.stream().filter(Boolean::booleanValue).count();
				return new BookCounts(count, deleted.size() - count);
			})
			.doOnNext(counts -> LOG.info("Books of a closed account: {} deleted, {} kept without owner", counts.deleted(),
					counts.kept())));
	}

	/** Whether a closed user's book stays: shared, or used by a tournament that has not started (F42). */
	private static boolean kept(Book book, Map<UUID, List<String>> uses) {
		return book.shared() || !uses.getOrDefault(book.id(), List.of()).isEmpty();
	}

	/** A book, or empty for an unknown one. */
	public Mono<Book> book(UUID id) {
		return repository.book(id);
	}

	/**
	 * The openings with these numbers, in the order given, a number given twice twice; empty when one of them is not
	 * in the book.
	 */
	public Mono<List<BookOpening>> openings(UUID bookId, List<Integer> numbers) {
		return repository.openings(bookId, numbers.stream().distinct().toList())
			.collectMap(BookOpening::number)
			.flatMap(byNumber -> numbers.stream().allMatch(byNumber::containsKey)
					? Mono.just(numbers.stream().map(byNumber::get).toList()) : Mono.empty());
	}

	/** The books the actor may choose, with the unstarted tournaments that use those the actor may manage. */
	Mono<List<BookView>> list(Account actor) {
		if (actor == null) {
			return Mono.error(new BookException(401, null, "server.books.signSeeOpeningBooks"));
		}
		Flux<Book> books = actor.admin() ? repository.all() : repository.choosable(actor.id());
		return use.unstartedUses()
			.flatMap(uses -> books.map(book -> view(book, actor, uses)).collectList());
	}

	/** A page of a book's openings, for its owner and the admin. */
	Mono<List<OpeningView>> openings(Account actor, UUID id, int from, int limit) {
		return readable(actor, id).flatMap(book -> repository
			.openings(id, Math.max(1, from), Math.max(1, Math.min(MAX_PAGE, limit)))
			.map(opening -> openingView(opening, book.variant()))
			.collectList());
	}

	/** Renames a book (its owner or the admin) or shares it with every user (the admin). */
	Mono<BookView> change(Account actor, UUID id, String name, Boolean shared) {
		return readable(actor, id).flatMap(book -> {
			Mono<Void> changes = Mono.empty();
			if (name != null) {
				String clean = name.strip();
				if (!validName(clean)) {
					return Mono.error(BookException.invalid("name", "server.books.betweenPrintableCharacters", "max", MAX_NAME));
				}
				changes = changes.then(repository.rename(id, clean));
			}
			if (shared != null) {
				if (!actor.admin()) {
					return Mono.error(BookException.forbidden("server.books.onlyAdminSharesBooks"));
				}
				changes = changes.then(repository.share(id, shared));
			}
			return changes.then(repository.book(id))
				.flatMap(changed -> use.unstartedUses().map(uses -> view(changed, actor, uses)))
				.doOnNext(changed -> LOG.info("Book {} changed by {}: {}", id, actor.username(), changed.name()));
		});
	}

	/** Deletes a book: its owner or the admin, unless a tournament that has not started uses it. */
	Mono<Void> delete(Account actor, UUID id) {
		return readable(actor, id).flatMap(book -> use.unstartedUses().flatMap(uses -> {
			List<String> users = uses.getOrDefault(id, List.of());
			if (!users.isEmpty()) {
				return Mono.error(BookException.conflict("server.books.bookUsedByTournaments", "users", String.join(", ", users)));
			}
			LOG.info("Book {} ({}) deleted by {}", book.name(), id, actor.username());
			return repository.delete(id);
		}));
	}

	/**
	 * Reads an uploaded book into numbered openings: line by line, never the whole file in memory, a compressed file
	 * through a temporary file. Answers the book and the first problems of the lines that were skipped.
	 */
	Mono<Upload> upload(Account actor, FilePart file, String requestedName, String requestedVariant) {
		if (actor == null) {
			return Mono.error(new BookException(401, null, "server.books.signUploadBook"));
		}
		if (file == null) {
			return Mono.error(BookException.invalid("file", "server.books.chooseFile"));
		}
		Optional<Variant> variant = requestedVariant == null || requestedVariant.isBlank() ? Optional.of(Variant.STANDARD)
				: Variant.of(requestedVariant.strip());
		if (variant.isEmpty()) {
			return Mono.error(BookException.invalid("variant", "server.books.standardChess"));
		}
		String name = requestedName == null || requestedName.isBlank() ? defaultName(file.filename())
				: requestedName.strip();
		if (!validName(name)) {
			return Mono.error(BookException.invalid("name", "server.books.betweenPrintableCharacters", "max", MAX_NAME));
		}
		return repository.count(actor.id()).flatMap(count -> count >= properties.maxBooks()
				? Mono.error(BookException.conflict("server.books.youHaveBooksMost", "count", count))
				: withLines(file, (format, lines) -> store(actor, name, format, variant.get(), lines)));
	}

	private Mono<Upload> store(Account actor, String name, BookFormat format, Variant variant, Flux<String> lines) {
		var book = new Book(UUID.randomUUID(), actor.id(), actor.username(), name, format, variant, false, 0, 0,
				Instant.now());
		Flux<BookReader.Read> reads = format == BookFormat.EPD
				? lines.index()
					.handle((line, sink) -> BookReader.epd(line.getT1().intValue() + 1, line.getT2(), variant)
						.ifPresent(sink::next))
				: Flux.defer(() -> {
					var games = new PgnGames(variant);
					return lines.index()
						.concatMapIterable(games::accept)
						.concatWith(Flux.defer(() -> Flux.fromIterable(games.finish())));
				});
		Mono<Upload> stored = Mono.defer(() -> {
			var tally = new Tally(properties.maxOpenings());
			return repository.insert(book)
				.thenMany(reads.handle(tally::count)
					.buffer(BookRepository.CHUNK)
					.concatMap(chunk -> repository.insert(book.id(), chunk)))
				.then(Mono.defer(() -> {
					if (tally.openings == 0) {
						return Mono.error(tally.problems.isEmpty() ? BookException.invalid("file", "server.books.noOpeningFile")
								: BookException.invalid("file", "server.books.noOpeningProblems", "problems",
										String.join("; ", tally.problems.stream().limit(3).toList())));
					}
					return repository.counted(book.id(), tally.openings, tally.skipped)
						.then(Mono.fromSupplier(() -> new Upload(view(new Book(book.id(), book.ownerId(), book.owner(),
								book.name(), format, variant, false, tally.openings, tally.skipped, book.uploadedAt()),
								actor, Map.of()), List.copyOf(tally.problems))));
				}));
		});
		return stored.as(transaction::transactional)
			.onErrorMap(DataBufferLimitException.class,
					e -> BookException.invalid("file", "server.books.lineLongerThanKb", "max", MAX_LINE / 1024))
			.doOnNext(upload -> LOG.info("Book {} uploaded by {}: {} openings, {} lines skipped", name,
					actor.username(), upload.book().openings(), upload.book().skipped()));
	}

	/**
	 * Hands the lines of an uploaded file and its format to {@code use}: a plain file straight from the request, a
	 * {@code .gz} or {@code .zip} (with one file) from a temporary file that is deleted afterwards, also after an
	 * error or a cancel.
	 */
	private <T> Mono<T> withLines(FilePart file, BiFunction<BookFormat, Flux<String>, Mono<T>> consumer) {
		String fileName = file.filename() == null ? "" : file.filename().toLowerCase(Locale.ROOT);
		boolean zip = fileName.endsWith(".zip");
		boolean gzip = fileName.endsWith(".gz");
		if (!zip) {
			Optional<BookFormat> format = BookFormat.ofFileName(fileName);
			if (format.isEmpty()) {
				return Mono.error(BookException.invalid("file", "server.books.epdPgnFileOne"));
			}
			if (!gzip) {
				return consumer.apply(format.get(), limited(decoded(file)));
			}
			return withTemporaryFile(file, path -> consumer.apply(format.get(), limited(unpacked(path, false))));
		}
		return withTemporaryFile(file, path -> edge.blocking(() -> zipEntry(path)).flatMap(entry -> {
			Optional<BookFormat> format = BookFormat.ofFileName(entry);
			if (format.isEmpty()) {
				return Mono.error(BookException.invalid("file", "server.books.zipHoldsNotEpd", "file", entry));
			}
			return consumer.apply(format.get(), limited(unpacked(path, true)));
		}));
	}

	private Flux<String> decoded(FilePart file) {
		var decoder = StringDecoder.allMimeTypes();
		decoder.setMaxInMemorySize(MAX_LINE);
		return decoder.decode(file.content(), ResolvableType.forClass(String.class), null, null);
	}

	/** The lines, failing once they hold more than the most a book may. */
	private Flux<String> limited(Flux<String> lines) {
		long max = properties.maxUploadBytes().toBytes();
		return Flux.defer(() -> {
			long[] read = { 0 };
			return lines.handle((line, sink) -> {
				read[0] += line.getBytes(StandardCharsets.UTF_8).length + 1L;
				if (read[0] > max) {
					sink.error(BookException.invalid("file", "server.books.bookHoldsMoreThan", "maxUploadBytes", properties.maxUploadBytes().toMegabytes()));
					return;
				}
				sink.next(line);
			});
		});
	}

	private <T> Mono<T> withTemporaryFile(FilePart file, Function<Path, Mono<T>> consumer) {
		return Mono.usingWhen(edge.blocking(() -> Files.createTempFile("bestnode-book-", ".upload")),
				path -> DataBufferUtils.write(file.content(), path).then(Mono.defer(() -> consumer.apply(path))),
				this::deleted, (path, error) -> deleted(path), this::deleted);
	}

	private Mono<Void> deleted(Path path) {
		return edge.blocking(() -> Files.deleteIfExists(path)).then();
	}

	/** The name of the one file in a zip. */
	private static String zipEntry(Path path) throws IOException {
		try (var zip = new ZipInputStream(Files.newInputStream(path))) {
			ZipEntry entry = nextFile(zip);
			if (entry == null) {
				throw BookException.invalid("file", "server.books.zipHoldsNoFile");
			}
			return entry.getName();
		}
	}

	/** The next file of a zip, past folders and what macOS adds ({@code __MACOSX/}, hidden {@code ._} files). */
	private static ZipEntry nextFile(ZipInputStream zip) throws IOException {
		ZipEntry entry = zip.getNextEntry();
		while (entry != null && (entry.isDirectory() || junk(entry.getName()))) {
			entry = zip.getNextEntry();
		}
		return entry;
	}

	static boolean junk(String entry) {
		String file = entry.substring(entry.lastIndexOf('/') + 1);
		return entry.startsWith("__MACOSX/") || file.startsWith(".");
	}

	/** The lines of a compressed file, read on a virtual thread, since {@code java.util.zip} reads by blocking. */
	private Flux<String> unpacked(Path path, boolean zip) {
		return edge.blockingFlux(Flux.using(() -> Unpacked.open(path, zip), unpacked -> Flux.generate(sink -> {
			try {
				String line = unpacked.line();
				if (line != null) {
					sink.next(line);
				}
				else if (unpacked.zip != null && nextFile(unpacked.zip) != null) {
					sink.error(BookException.invalid("file", "server.books.zipWithOneFile"));
				}
				else {
					sink.complete();
				}
			}
			catch (IOException e) {
				sink.error(BookException.invalid("file", "server.books.fileCannotUnpacked", "problem", e.getMessage()));
			}
		}), Unpacked::close));
	}

	private BookView view(Book book, Account actor, Map<UUID, List<String>> uses) {
		boolean mine = Objects.equals(book.ownerId(), actor.id()) && (book.ownerId() != null || actor.yolo());
		return new BookView(book.id(), book.name(), book.format(), book.variant(), book.openings(), book.skipped(),
				book.owner(), book.shared(), book.uploadedAt(), mine,
				mine || actor.admin() ? uses.getOrDefault(book.id(), List.of()) : List.of());
	}

	/** A book the actor may read the lines of: its owner and the admin; 404 for one the actor may not even see. */
	private Mono<Book> readable(Account actor, UUID id) {
		if (actor == null) {
			return Mono.error(new BookException(401, null, "server.books.signSeeOpeningBooks"));
		}
		return repository.book(id).switchIfEmpty(Mono.error(BookException::unknown)).flatMap(book -> {
			if (actor.admin() || (book.ownerId() != null && book.ownerId().equals(actor.id()))) {
				return Mono.just(book);
			}
			return Mono.error(book.shared() ? BookException.forbidden("server.books.onlyBookSOwner")
					: BookException.unknown());
		});
	}

	private static OpeningView openingView(BookOpening opening, Variant variant) {
		var position = Position.of(opening.fen(), variant);
		List<String> san = new ArrayList<>();
		for (String uci : opening.moves()) {
			san.add(position.san(uci));
			position.play(uci);
		}
		return new OpeningView(opening.number(), opening.fen(), opening.moves(), san, opening.name(), position.fen());
	}

	private static boolean validName(String name) {
		return !name.isEmpty() && name.length() <= MAX_NAME && name.chars().noneMatch(Character::isISOControl);
	}

	/** The file's name without its extensions, as a book's name. */
	static String defaultName(String fileName) {
		String name = fileName == null ? "" : fileName.strip();
		int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		name = name.substring(slash + 1);
		String lower = name.toLowerCase(Locale.ROOT);
		for (String extension : List.of(".zip", ".gz", ".epd", ".pgn")) {
			if (lower.endsWith(extension)) {
				name = name.substring(0, name.length() - extension.length());
				lower = lower.substring(0, lower.length() - extension.length());
			}
		}
		name = name.strip();
		return name.length() > MAX_NAME ? name.substring(0, MAX_NAME) : name.isEmpty() ? "Book" : name;
	}

	/**
	 * A book as its users see it.
	 *
	 * @param mine whether the viewer uploaded it
	 * @param usedBy the tournaments that have not started yet and use it; only for its owner and the admin
	 */
	public record BookView(UUID id, String name, BookFormat format, Variant variant, int openings, int skipped,
			String owner, boolean shared, Instant uploadedAt, boolean mine, List<String> usedBy) {
	}

	/** An uploaded book and the first problems of the lines that were skipped. */
	public record Upload(BookView book, List<String> problems) {
	}

	/**
	 * One opening of a book's preview.
	 *
	 * @param san the moves in SAN
	 * @param endFen the position after the moves
	 */
	public record OpeningView(int number, String fen, List<String> moves, List<String> san, String name,
			String endFen) {
	}

	/** What an upload has read so far: lives in the upload's subscription. */
	private static final class Tally {

		private final int max;

		private int openings;

		private int skipped;

		private final List<String> problems = new ArrayList<>();

		Tally(int max) {
			this.max = max;
		}

		void count(BookReader.Read read, SynchronousSink<BookOpening> sink) {
			if (read.opening() == null) {
				skipped++;
				if (problems.size() < BookReader.MAX_PROBLEMS) {
					problems.add("line " + read.line() + ": " + read.problem());
				}
				return;
			}
			if (openings == max) {
				sink.error(BookException.invalid("file", "server.books.moreThanOpenings", "max", max));
				return;
			}
			openings++;
			sink.next(new BookOpening(openings, read.opening().fen(), read.opening().moves(), read.opening().name()));
		}
	}

	/** Splits the lines of a PGN file into games: a tag after movetext starts the next one. */
	static final class PgnGames {

		private final Variant variant;

		private final List<String> lines = new ArrayList<>();

		private int first;

		private boolean movetext;

		/** Whether a {@code {comment}} is open at the end of the line before. */
		private boolean comment;

		PgnGames(Variant variant) {
			this.variant = variant;
		}

		List<BookReader.Read> accept(Tuple2<Long, String> line) {
			int number = line.getT1().intValue() + 1;
			String text = line.getT2();
			String stripped = text.strip();
			List<BookReader.Read> done = List.of();
			// a line starting with "[" in a comment that spans lines does not start the next game
			if (stripped.startsWith("[") && movetext && !comment) {
				done = finish();
			}
			if (lines.isEmpty()) {
				first = number;
			}
			lines.add(text);
			if (!stripped.isEmpty() && (comment || !stripped.startsWith("["))) {
				movetext = true;
				for (char c : text.toCharArray()) {
					comment = c == '{' || (comment && c != '}');
				}
			}
			return done;
		}

		List<BookReader.Read> finish() {
			List<BookReader.Read> read = lines.isEmpty() ? List.of()
					: BookReader.pgn(first, List.copyOf(lines), variant).map(List::of).orElse(List.of());
			lines.clear();
			movetext = false;
			comment = false;
			return read;
		}
	}

	/** A compressed file opened for reading lines; the zip itself where there is one. */
	private record Unpacked(BufferedReader reader, ZipInputStream zip) implements Closeable {

		/**
		 * The next line, or {@code null} at the end; a line longer than {@link #MAX_LINE} characters fails before it is
		 * held, so that a small archive of one endless line cannot fill the memory.
		 */
		String line() throws IOException {
			var line = new StringBuilder();
			int c = reader.read();
			if (c < 0) {
				return null;
			}
			while (c >= 0 && c != '\n') {
				if (line.length() >= MAX_LINE) {
					throw BookException.invalid("file", "server.books.lineLongerThanKb", "max", MAX_LINE / 1024);
				}
				line.append((char) c);
				c = reader.read();
			}
			int last = line.length() - 1;
			if (last >= 0 && line.charAt(last) == '\r') {
				line.setLength(last);
			}
			return line.toString();
		}

		static Unpacked open(Path path, boolean zip) throws IOException {
			InputStream file = Files.newInputStream(path);
			try {
				if (zip) {
					var unzip = new ZipInputStream(file);
					nextFile(unzip);
					return new Unpacked(new BufferedReader(new InputStreamReader(unzip, StandardCharsets.UTF_8)), unzip);
				}
				return new Unpacked(new BufferedReader(new InputStreamReader(new GZIPInputStream(file), StandardCharsets.UTF_8)),
						null);
			}
			catch (IOException e) {
				file.close();
				throw e;
			}
		}

		@Override
		public void close() {
			try {
				reader.close();
			}
			catch (IOException e) {
				LOG.debug("Closing an unpacked book failed: {}", e.getMessage());
			}
		}
	}
}
