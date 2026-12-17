package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.server.i18n.Text;
import ch.fahsel.bestnode.server.i18n.Translatable;
import com.fasterxml.jackson.annotation.JsonIgnore;

import ch.fahsel.bestnode.server.account.Account;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.http.codec.multipart.FormFieldPart;
import org.springframework.http.codec.multipart.Part;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Opening books over HTTP (F19): list, upload, preview, rename, share and delete. */
@RestController
@RequestMapping("/api/books")
class BookController {

	private final Books books;

	private final BookProperties properties;

	BookController(Books books, BookProperties properties) {
		this.books = books;
		this.properties = properties;
	}

	@GetMapping
	Mono<List<Books.BookView>> books(@AuthenticationPrincipal Account account) {
		return books.list(account);
	}

	/** Uploads a book: the multipart fields {@code file}, and optionally {@code name} and {@code variant}. */
	@PostMapping
	Mono<ResponseEntity<Books.Upload>> upload(@AuthenticationPrincipal Account account, ServerWebExchange exchange) {
		// A file part beyond spring.webflux.multipart.max-disk-usage-per-part (the book limit) fails while the request
		// is read, before Books sees it: a refusal of the upload, not a server error (2026-12-14). The reader's other
		// size limits (a form field, part headers) end the same way.
		return exchange.getMultipartData()
			.onErrorMap(DataBufferLimitException.class, error -> BookException.invalid("file",
					"server.books.uploadTooLargeBook", "maxUploadBytes", properties.maxUploadBytes().toMegabytes()))
			.flatMap(parts -> books
				.upload(account, parts.getFirst("file") instanceof FilePart file ? file : null, field(parts, "name"),
						field(parts, "variant"))
				.map(upload -> ResponseEntity.status(HttpStatus.CREATED).body(upload)));
	}

	@GetMapping("/{id}/openings")
	Mono<List<Books.OpeningView>> openings(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestParam(defaultValue = "1") int from, @RequestParam(defaultValue = "50") int limit) {
		return books.openings(account, id, from, limit);
	}

	@PatchMapping("/{id}")
	Mono<Books.BookView> change(@AuthenticationPrincipal Account account, @PathVariable UUID id,
			@RequestBody BookChange change) {
		return books.change(account, id, change == null ? null : change.name(), change == null ? null : change.shared());
	}

	@DeleteMapping("/{id}")
	Mono<ResponseEntity<Void>> delete(@AuthenticationPrincipal Account account, @PathVariable UUID id) {
		return books.delete(account, id).thenReturn(ResponseEntity.noContent().build());
	}

	@ExceptionHandler(BookException.class)
	ResponseEntity<BookFailure> refused(BookException exception) {
		return ResponseEntity.status(exception.status())
			.body(new BookFailure(exception.status(), exception.field(), exception.getMessage(), exception.text()));
	}

	private static String field(MultiValueMap<String, Part> parts, String name) {
		return parts.getFirst(name) instanceof FormFieldPart field ? field.value() : null;
	}

	/**
	 * A change of a book.
	 *
	 * @param name a new name, or {@code null}
	 * @param shared whether every user may choose it, or {@code null}; admins only
	 */
	record BookChange(String name, Boolean shared) {
	}

	/** Why a request was refused, as a tournament's {@code Failure} says it. */
	record BookFailure(int status, String field, String reason, @JsonIgnore Text text) implements Translatable {

		@Override
		public BookFailure in(String language) {
			return new BookFailure(status, field, text.in(language), text);
		}
	}
}
