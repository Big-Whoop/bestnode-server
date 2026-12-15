package ch.fahsel.bestnode.server.account;

import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * A closed user's opening books (F42): the private ones that no tournament before its start uses are deleted, the
 * others are kept without owner for the admins. Implemented by {@code book}, so that {@code account} does not depend
 * on it.
 */
public interface UserBooks {

	/** What closing the account would do to the user's books. */
	Mono<BookCounts> books(UUID userId);

	/** Deletes or keeps the user's books as closing an account does; emits what it did. */
	Mono<BookCounts> release(UUID userId);

	/**
	 * @param deleted books deleted with the account
	 * @param kept books kept without owner: shared, or used by a tournament that has not started
	 */
	record BookCounts(int deleted, int kept) {
	}
}
