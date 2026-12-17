package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Text;
import java.time.Duration;

/**
 * Why an account request is refused: the HTTP status, the field it concerns and the reason by key (F48), answered as
 * JSON in the shape of the tournaments' failures and in the request's language. Its message is the English reason.
 */
public final class Refusal extends IllegalStateException {

	private final int status;

	private final String field;

	private final transient Text text;

	private final Duration retryAfter;

	Refusal(int status, String field, String key, Object... params) {
		this(status, field, Text.of(key, params), null);
	}

	Refusal(int status, String field, Text text, Duration retryAfter) {
		super(text.english());
		this.status = status;
		this.field = field;
		this.text = text;
		this.retryAfter = retryAfter;
	}

	static Refusal invalid(String field, String key, Object... params) {
		return new Refusal(400, field, key, params);
	}

	static Refusal invalid(String field, Text reason) {
		return new Refusal(400, field, reason, null);
	}

	static Refusal unauthorized(String key, Object... params) {
		return new Refusal(401, null, key, params);
	}

	static Refusal forbidden(String key, Object... params) {
		return new Refusal(403, null, key, params);
	}

	static Refusal notFound(String key, Object... params) {
		return new Refusal(404, null, key, params);
	}

	static Refusal conflict(String field, String key, Object... params) {
		return new Refusal(409, field, key, params);
	}

	static Refusal tooMany(Duration retryAfter) {
		return new Refusal(429, null, Text.of("server.account.tooMany"), retryAfter);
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

	/** How long to wait, for a 429; otherwise {@code null}. */
	public Duration retryAfter() {
		return retryAfter;
	}
}
