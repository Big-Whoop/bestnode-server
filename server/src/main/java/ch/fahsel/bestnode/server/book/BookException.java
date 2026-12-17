package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.server.i18n.Text;

/**
 * A request about books that is refused (F19), with the HTTP status, the request field it concerns, if any, and the
 * reason by key (F48); the controller answers it like a tournament's {@code Failure}.
 */
public final class BookException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final int status;

	private final String field;

	private final transient Text text;

	BookException(int status, String field, String key, Object... params) {
		this(status, field, Text.of(key, params));
	}

	BookException(int status, String field, Text text) {
		super(text.english());
		this.status = status;
		this.field = field;
		this.text = text;
	}

	static BookException invalid(String field, String key, Object... params) {
		return new BookException(400, field, key, params);
	}

	static BookException forbidden(String key, Object... params) {
		return new BookException(403, null, key, params);
	}

	static BookException unknown() {
		return new BookException(404, null, "server.books.unknown");
	}

	static BookException conflict(String key, Object... params) {
		return new BookException(409, null, key, params);
	}

	public int status() {
		return status;
	}

	public String field() {
		return field;
	}

	/** The reason by key. */
	public Text text() {
		return text;
	}
}
