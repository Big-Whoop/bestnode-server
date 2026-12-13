package ch.fahsel.bestnode.server.book;

/**
 * A request about books that is refused (F19), with the HTTP status, the request field it concerns, if any, and the
 * reason in words; the controller answers it like a tournament's {@code Failure}.
 */
public final class BookException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final int status;

	private final String field;

	BookException(int status, String field, String reason) {
		super(reason);
		this.status = status;
		this.field = field;
	}

	static BookException invalid(String field, String reason) {
		return new BookException(400, field, reason);
	}

	static BookException forbidden(String reason) {
		return new BookException(403, null, reason);
	}

	static BookException unknown() {
		return new BookException(404, null, "the book is unknown");
	}

	static BookException conflict(String reason) {
		return new BookException(409, null, reason);
	}

	public int status() {
		return status;
	}

	public String field() {
		return field;
	}
}
