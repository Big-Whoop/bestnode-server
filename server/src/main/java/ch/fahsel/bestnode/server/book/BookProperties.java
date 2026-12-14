package ch.fahsel.bestnode.server.book;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Limits of opening books (F19).
 *
 * @param maxUploadBytes the most an uploaded book may hold, uncompressed
 * @param maxOpenings the most openings a book may hold
 * @param maxBooks the most books a user may have
 */
@ConfigurationProperties("bestnode.books")
public record BookProperties(@DefaultValue("256MB") DataSize maxUploadBytes, @DefaultValue("4000000") int maxOpenings,
		@DefaultValue("50") int maxBooks) {

	public BookProperties {
		if (maxUploadBytes.toBytes() < 1 || maxOpenings < 1 || maxBooks < 1) {
			throw new IllegalArgumentException("bestnode.books limits must be at least 1");
		}
	}
}
