package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Whose engines may join a tournament (F41): the owner's from one client, the owner's from several clients, other
 * users'. The choices concern only the owner's own engines; other users' engines follow F05 and F30.
 */
public enum EngineJoin {

	/** Several of the owner's engines from one client: a test on one machine. */
	@JsonProperty("same-client")
	SAME_CLIENT,

	/** The owner's engines from several clients, one per client: their machines against each other. */
	@JsonProperty("other-clients")
	OTHER_CLIENTS,

	/** Other users' engines. */
	@JsonProperty("other-users")
	OTHER_USERS;

	/** A new tournament's choice: only other users' engines, the owner's stay out. */
	static final List<EngineJoin> DEFAULT = List.of(OTHER_USERS);

	/** What settings stored before F41 allow: everyone, as before. */
	static final List<EngineJoin> ALL = List.of(values());

	/**
	 * Why the owner's engines on {@code ownerClients} (one client per engine, the same client again for each further
	 * engine on it) may not all be in a tournament that lets {@code join} in, or empty when they may.
	 */
	static Optional<String> ownerProblem(Collection<EngineJoin> join, List<String> ownerClients) {
		if (ownerClients.isEmpty()) {
			return Optional.empty();
		}
		boolean sameClient = join.contains(SAME_CLIENT);
		boolean otherClients = join.contains(OTHER_CLIENTS);
		if (!sameClient && !otherClients) {
			return Optional.of("this tournament takes no engines of its owner");
		}
		Set<String> clients = new HashSet<>(ownerClients);
		if (!otherClients && clients.size() > 1) {
			return Optional.of("this tournament takes the owner's engines from only one client");
		}
		if (!sameClient && clients.size() < ownerClients.size()) {
			return Optional.of("this tournament takes one engine per client of the owner");
		}
		return Optional.empty();
	}

	/** Why another user's engine may not join a tournament that lets {@code join} in, or empty when it may. */
	static Optional<String> otherUserProblem(Collection<EngineJoin> join) {
		return join.contains(OTHER_USERS) ? Optional.empty()
				: Optional.of("this tournament takes only its owner's engines");
	}

}
