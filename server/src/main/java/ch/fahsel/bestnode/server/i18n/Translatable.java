package ch.fahsel.bestnode.server.i18n;

/**
 * An answer that carries a text of the server's (F48), such as a refusal: written as JSON in the language of the
 * request by {@link TranslatingEncoder}, with today's shape.
 */
public interface Translatable {

	/** The same answer with its text in a language. */
	Object in(String language);
}
