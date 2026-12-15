package ch.fahsel.bestnode.server.account;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * What a user's account means for the tournaments and series (F42): what closing or blocking it would end, doing
 * that, and a rename. Implemented by {@code tournament}, so that {@code account} does not depend on it.
 */
public interface UserTournaments {

	/** What the user has in the tournaments and series now. */
	Mono<UserFootprint> footprint(UUID userId, String username);

	/**
	 * Takes the user out of the tournaments: entries, slots, requests and fillers before the start removed, running
	 * entries withdrawn. A closed user's tournaments that have not started are deleted, the others lose their owner, and
	 * their series end without owner; a blocked user's tournaments leave the queue and their series pause. Emits what it
	 * did.
	 */
	Mono<UserFootprint> leave(UUID userId, String username, boolean closing, Instant now);

	/** An unblocked user's tournaments may start at their start time again. */
	Mono<Void> unblocked(UUID userId);

	/** Whether the user has an entry, a slot, a request or a filler in a tournament that is not finished. */
	Mono<Boolean> involved(String username);

	/** The user's tournaments and series show the new username. */
	Mono<Void> renamed(UUID userId, String username);

	/** The clients connected now, by {@code username/client}. */
	Mono<Set<String>> connectedClients();

	/**
	 * A user's part in the tournaments.
	 *
	 * @param entriesBeforeStart entries, slots, requests and fillers in tournaments that have not started
	 * @param entriesRunning active entries in running tournaments
	 * @param gamesRunning games the user's engines play now
	 * @param ownedUnstarted owned tournaments that have not started (registering, queued, cancelled before the start)
	 * @param ownedRunning owned running tournaments
	 * @param ownedOver owned finished or cancelled tournaments
	 * @param series series the user owns that have not ended
	 */
	record UserFootprint(int entriesBeforeStart, int entriesRunning, int gamesRunning, int ownedUnstarted,
			int ownedRunning, int ownedOver, int series) {

		/** Nothing. */
		public static final UserFootprint NONE = new UserFootprint(0, 0, 0, 0, 0, 0, 0);
	}
}
