package ch.fahsel.bestnode.server.account;

import java.time.Duration;

/**
 * Why an account request is refused: the HTTP status, the field it concerns and the reason, answered as JSON in the
 * shape of the tournaments' failures.
 */
public final class Refusal extends IllegalStateException {

	private final int status;

	private final String field;

	private final Duration retryAfter;

	Refusal(int status, String field, String reason) {
		this(status, field, reason, null);
	}

	Refusal(int status, String field, String reason, Duration retryAfter) {
		super(reason);
		this.status = status;
		this.field = field;
		this.retryAfter = retryAfter;
	}

	static Refusal invalid(String field, String reason) {
		return new Refusal(400, field, reason);
	}

	static Refusal unauthorized(String reason) {
		return new Refusal(401, null, reason);
	}

	static Refusal forbidden(String reason) {
		return new Refusal(403, null, reason);
	}

	static Refusal notFound(String reason) {
		return new Refusal(404, null, reason);
	}

	static Refusal conflict(String field, String reason) {
		return new Refusal(409, field, reason);
	}

	static Refusal tooMany(Duration retryAfter) {
		return new Refusal(429, null, "too many attempts; try again later", retryAfter);
	}

	public int status() {
		return status;
	}

	public String field() {
		return field;
	}

	/** How long to wait, for a 429; otherwise {@code null}. */
	public Duration retryAfter() {
		return retryAfter;
	}
}
