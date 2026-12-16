package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The clients connected at one moment, the engines each reported and its limits. */
public interface Lobby {

	/** The names of the connected clients. */
	Set<String> clients();

	/** Whether the client is connected. */
	default boolean connected(String client) {
		return clients().contains(client);
	}

	/** The engines of a connected client in the order it reported them; empty until it has reported them. */
	List<Player> players(String client);

	/** One engine of a connected client, by its name in the client's configuration. */
	default Optional<Player> player(String client, String engine) {
		return players(client).stream().filter(player -> player.engine().name().equals(engine)).findFirst();
	}

	/** Whether the client has reported its engines. */
	default boolean reported(String client) {
		return limits(client).isPresent();
	}

	/**
	 * How many engines the client lets be loaded and busy at once, once it has reported its engines;
	 * {@link Limits#ONE_GAME} for a client that sent none (ADR 0019).
	 */
	Optional<Limits> limits(String client);

	/** The lowering a connected client announced with its engines (F44), if any. */
	default Optional<Lowering> lowering(String client) {
		return Optional.empty();
	}

	/** When a connected client connected, and what it said in its {@code hello} (F43); empty for an unknown one. */
	default Optional<ClientInfo> info(String client) {
		return Optional.empty();
	}

	/**
	 * What the server knows about a connected client's connection (F43).
	 *
	 * @param connectedAt when it signed in
	 * @param software name and version of its program from its {@code hello}, or {@code null}
	 * @param protocol the protocol version it speaks, as {@code major.minor}
	 */
	record ClientInfo(Instant connectedAt, String software, String protocol) {
	}
}
