package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;
import ch.fahsel.bestnode.server.i18n.Translatable;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Why a request was refused: the HTTP status, the field it concerns, if any, and the reason, built from a key of the
 * language files and answered in the request's language (F48).
 *
 * @param status 400 invalid, 401 not signed in, 403 not allowed, 404 unknown, 409 not in this status, 422 an entry the
 *        checks refuse
 * @param field the request field, or {@code null}
 * @param reason in words: English, or the request's language once answered
 * @param text the reason by key
 */
public record Failure(int status, String field, String reason, @JsonIgnore Text text) implements Translatable {

	Failure(int status, String field, Text text) {
		this(status, field, text.english(), text);
	}

	@Override
	public Failure in(String language) {
		return new Failure(status, field, text.in(language), text);
	}

	static Failure invalid(String field, String key, Object... params) {
		return invalid(field, Text.of(key, params));
	}

	static Failure invalid(String field, Text reason) {
		return new Failure(400, field, reason);
	}

	static Failure unauthorized(String key, Object... params) {
		return new Failure(401, null, Text.of(key, params));
	}

	static Failure forbidden(String key, Object... params) {
		return new Failure(403, null, Text.of(key, params));
	}

	static Failure unknown(String key, Object... params) {
		return new Failure(404, null, Text.of(key, params));
	}

	static Failure conflict(String key, Object... params) {
		return conflict(Text.of(key, params));
	}

	static Failure conflict(Text reason) {
		return new Failure(409, null, reason);
	}

	static Failure refused(String key, Object... params) {
		return refused(Text.of(key, params));
	}

	static Failure refused(Text reason) {
		return new Failure(422, null, reason);
	}

	static Failure refused(String field, Text reason) {
		return new Failure(422, field, reason);
	}
}
