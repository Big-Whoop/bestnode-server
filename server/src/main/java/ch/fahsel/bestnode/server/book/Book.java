package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.protocol.Variant;
import java.time.Instant;
import java.util.UUID;

/**
 * An opening book (F19): a numbered list of openings, uploaded once by a user.
 *
 * @param id the book
 * @param ownerId the user who uploaded it, or {@code null} for one uploaded in yolo mode
 * @param owner the username of that user
 * @param name 1 to 80 characters
 * @param format how the file was written
 * @param variant the rules its openings are played under
 * @param shared whether every user may choose it for a tournament; set by an admin
 * @param openings how many openings it has, numbered from 1
 * @param skipped how many lines of the file were not openings
 * @param uploadedAt when it was uploaded
 */
public record Book(UUID id, UUID ownerId, String owner, String name, BookFormat format, Variant variant,
		boolean shared, int openings, int skipped, Instant uploadedAt) {
}
