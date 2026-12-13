package ch.fahsel.bestnode.server.book;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * Which tournaments that have not started yet use which book (F19): such a book cannot be deleted, and its owner
 * sees them. Implemented by the tournaments, so that books need not know them.
 */
public interface BookUse {

	/** The names of the tournaments that have not started, by the book they use. */
	Mono<Map<UUID, List<String>>> unstartedUses();
}
