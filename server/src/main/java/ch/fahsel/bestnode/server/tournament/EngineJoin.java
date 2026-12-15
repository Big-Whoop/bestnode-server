package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Whose engines may join a tournament by auto-join (F41): the owner's from the client that already has one of the
 * owner's engines in it, the owner's from other clients, other users'. The choices bind only auto-join: engines entered
 * by hand, engine slots, requests and fillers are never refused for them.
 */
public enum EngineJoin {

	/** A further engine of the owner from a client that already has one of the owner's engines in the tournament. */
	@JsonProperty("same-client")
	SAME_CLIENT,

	/** An engine of the owner from a client other than those of the owner's engines already in the tournament. */
	@JsonProperty("other-clients")
	OTHER_CLIENTS,

	/** Other users' engines. */
	@JsonProperty("other-users")
	OTHER_USERS;

	/** A new tournament's choice: only other users' engines join by themselves, the owner's stay out. */
	static final List<EngineJoin> DEFAULT = List.of(OTHER_USERS);

	/** What settings stored before F41 allow: everyone, as before. */
	static final List<EngineJoin> ALL = List.of(values());

	/**
	 * Why an engine of the owner on {@code client} may not join by auto-join next to the owner's engines already in or
	 * bound for the tournament on {@code ownerClients}, or empty when it may: one on the same client needs
	 * {@link #SAME_CLIENT}, one on another client {@link #OTHER_CLIENTS}, and the owner's first engine either.
	 */
	static Optional<String> ownerProblem(Collection<EngineJoin> join, String client, Collection<String> ownerClients) {
		boolean sameClient = join.contains(SAME_CLIENT);
		boolean otherClients = join.contains(OTHER_CLIENTS);
		if (!sameClient && !otherClients) {
			return Optional.of("auto-join takes no engines of the tournament's owner");
		}
		if (!sameClient && ownerClients.contains(client)) {
			return Optional.of("auto-join takes no second engine of the owner from " + client);
		}
		if (!otherClients && ownerClients.stream().anyMatch(other -> !other.equals(client))) {
			return Optional.of("auto-join takes the owner's engines only from the client already in");
		}
		return Optional.empty();
	}

	/** Why another user's engine may not join by auto-join a tournament that lets {@code join} in. */
	static Optional<String> otherUserProblem(Collection<EngineJoin> join) {
		return join.contains(OTHER_USERS) ? Optional.empty()
				: Optional.of("auto-join takes no other users' engines");
	}

}
