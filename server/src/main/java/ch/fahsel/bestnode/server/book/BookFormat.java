package ch.fahsel.bestnode.server.book;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Locale;
import java.util.Optional;

/** How a book's file is written (F19). */
public enum BookFormat {

	/** One position per line, with optional operations such as {@code id}. */
	@JsonProperty("epd")
	EPD("epd"),

	/** One opening line per game. */
	@JsonProperty("pgn")
	PGN("pgn");

	private final String value;

	BookFormat(String value) {
		this.value = value;
	}

	/** The value in JSON and in the database. */
	public String value() {
		return value;
	}

	static Optional<BookFormat> of(String value) {
		for (BookFormat format : values()) {
			if (format.value.equals(value)) {
				return Optional.of(format);
			}
		}
		return Optional.empty();
	}

	/** The format a file name says, by its extension, ignoring a {@code .gz}; empty for another one. */
	static Optional<BookFormat> ofFileName(String fileName) {
		String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
		if (name.endsWith(".gz")) {
			name = name.substring(0, name.length() - 3);
		}
		int dot = name.lastIndexOf('.');
		return dot < 0 ? Optional.empty() : of(name.substring(dot + 1));
	}
}
