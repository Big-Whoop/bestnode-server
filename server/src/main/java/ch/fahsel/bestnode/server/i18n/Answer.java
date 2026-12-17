package ch.fahsel.bestnode.server.i18n;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * A refused request as JSON, in the shape of the tournaments' failures, for the parts of the server without a
 * failure of their own (F48).
 *
 * @param status the HTTP status
 * @param field the request field, or {@code null}
 * @param reason in words: English, or the request's language once answered
 * @param text the reason by key
 */
public record Answer(int status, String field, String reason, @JsonIgnore Text text) implements Translatable {

	/** A refusal with its reason by key. */
	public static Answer of(int status, String field, Text text) {
		return new Answer(status, field, text.english(), text);
	}

	@Override
	public Answer in(String language) {
		return new Answer(status, field, text.in(language), text);
	}
}
