package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * The signed-in clients, the engines they reported and their limits. Every change publishes an immutable {@link Lobby};
 * changes are serialized, so that the sink is never emitted to concurrently. When the server stops, it closes every
 * client with 1012, after the tournaments have interrupted their games and before the web server stops (F06).
 */
@Component
class ClientRegistry implements PlayerDirectory, SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(ClientRegistry.class);

	private boolean running;

	/** Set by {@link #stop()}: a client that signs in afterwards is closed with 1012 at once. */
	private boolean stopped;

	private final Map<String, Present> clients = new HashMap<>();

	private final Sinks.Many<Lobby> lobbies = Sinks.many().replay().latest();

	private final Set<String> configured;

	ClientRegistry(ClientsProperties clients) {
		this.configured = clients.clients().stream().map(ClientsProperties.Client::name).collect(Collectors.toUnmodifiableSet());
		publish();
	}

	@Override
	public Set<String> configuredClients() {
		return configured;
	}

	@Override
	public Flux<Lobby> lobby() {
		return lobbies.asFlux();
	}

	/**
	 * Adds a client. A connection of the same client that is still registered is replaced and closed with 4005: the
	 * client is back before the server noticed that it was gone (F06).
	 */
	synchronized void register(Connection connection) {
		if (stopped) {
			// A client that reconnects at once while the server stops: it is closed again and comes back later.
			connection.closeWith(LinkRefusal.SERVICE_RESTART, "the server restarts");
			return;
		}
		Present former = clients.put(connection.client(), new Present(connection, List.of(), null));
		publish();
		if (former != null) {
			LOG.info("Client {} connected again; its former connection is closed", connection.client());
			former.connection().closeWith(LinkRefusal.REPLACED, "replaced by a new connection of the same client");
		}
	}

	@Override
	public synchronized void start() {
		running = true;
		stopped = false;
	}

	/** Closes every client with 1012: the server restarts, so the clients come back by themselves. */
	@Override
	public synchronized void stop() {
		running = false;
		stopped = true;
		if (!clients.isEmpty()) {
			LOG.info("Closing {} client connections: the server stops", clients.size());
		}
		clients.values()
			.forEach(present -> present.connection().closeWith(LinkRefusal.SERVICE_RESTART, "the server restarts"));
	}

	@Override
	public synchronized boolean isRunning() {
		return running;
	}

	/** After the tournament director, which interrupts the games, and before the web server's graceful shutdown. */
	@Override
	public int getPhase() {
		return DEFAULT_PHASE - 512;
	}

	synchronized void engines(Connection connection, List<EngineDescription> engines, Limits limits) {
		Present present = clients.get(connection.client());
		if (present != null && present.connection() == connection) {
			List<Player> players = engines.stream().map(connection::player).toList();
			clients.put(connection.client(), new Present(connection, players, limits));
			publish();
		}
	}

	synchronized void unregister(Connection connection) {
		Present present = clients.get(connection.client());
		if (present != null && present.connection() == connection) {
			clients.remove(connection.client());
			publish();
		}
	}

	private void publish() {
		lobbies.tryEmitNext(new Snapshot(Map.copyOf(clients)));
	}

	/** A connected client; {@code limits} is {@code null} until it has reported its engines. */
	private record Present(Connection connection, List<Player> players, Limits limits) {
	}

	private record Snapshot(Map<String, Present> present) implements Lobby {

		@Override
		public Set<String> clients() {
			return present.keySet();
		}

		@Override
		public List<Player> players(String client) {
			Present found = present.get(client);
			return found == null ? List.of() : found.players();
		}

		@Override
		public Optional<Limits> limits(String client) {
			return Optional.ofNullable(present.get(client)).map(Present::limits);
		}
	}
}
