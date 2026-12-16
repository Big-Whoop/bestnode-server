package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.LimitsCheck;
import ch.fahsel.bestnode.protocol.LimitsState;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.server.game.ClientNotices;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ch.fahsel.bestnode.server.account.ClientRevocations;
import org.springframework.context.SmartLifecycle;
import reactor.core.Disposable;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * The signed-in clients, the engines they reported and their limits. Every change publishes an immutable {@link Lobby};
 * changes are serialized, so that the sink is never emitted to concurrently. When the server stops, it closes every
 * client with 1012, after the tournaments have interrupted their games and before the web server stops (F06).
 */
@Component
class ClientRegistry implements PlayerDirectory, ClientNotices, SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(ClientRegistry.class);

	private boolean running;

	/** Set by {@link #stop()}: a client that signs in afterwards is closed with 1012 at once. */
	private boolean stopped;

	/** Set when the server stops for a scheduled update (F27): clients are closed with 1001 instead of 1012. */
	private boolean goingAway;

	private final Map<String, Present> clients = new HashMap<>();

	/**
	 * The last {@code maintenance} each client was sent (F27): a client that comes back before its former connection
	 * was noticed as gone stays in the lobby, so the director does not tell it again; the registry does.
	 */
	private final Map<String, Maintenance> told = new HashMap<>();

	private final Sinks.Many<Lobby> lobbies = Sinks.many().replay().latest();

	private final ClientRevocations revocations;

	/** Closes the clients whose token stopped working (F05). */
	private Disposable revoking;

	ClientRegistry(ClientRevocations revocations) {
		this.revocations = revocations;
		publish();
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
		register(connection, null);
	}

	/** Adds a client with the software it named in its {@code hello} (F43). */
	synchronized void register(Connection connection, String software) {
		if (stopped) {
			// A client that reconnects at once while the server stops: it is closed again and comes back later.
			closeForStop(connection);
			return;
		}
		Present former = clients.put(connection.client(),
				new Present(connection, List.of(), null, null, software, Instant.now()));
		publish();
		if (former != null) {
			LOG.info("Client {} connected again; its former connection is closed", connection.client());
			former.connection().closeWith(LinkRefusal.REPLACED, "replaced by a new connection of the same client");
			Maintenance last = told.get(connection.client());
			if (last != null && connection.knows(Maintenance.SINCE_MINOR)) {
				connection.send(last);
			}
		}
	}

	@Override
	public synchronized void start() {
		running = true;
		stopped = false;
		if (revoking == null) {
			revoking = revocations.revoked().subscribe(this::revoke);
		}
	}

	/**
	 * A client whose token stopped working is closed with 4001; a renamed one with 1012, so that it connects again by
	 * itself and comes back under its new name.
	 */
	private synchronized void revoke(ClientRevocations.Revocation revocation) {
		Present present = clients.get(revocation.client());
		if (present == null) {
			return;
		}
		if (revocation.renamed()) {
			LOG.info("Client {} is closed to come back under its new name", revocation.client());
			present.connection().closeWith(LinkRefusal.SERVICE_RESTART, "the client was renamed; connect again");
		}
		else {
			LOG.info("Client {} is closed: its token no longer works", revocation.client());
			present.connection().closeWith(LinkRefusal.UNKNOWN_TOKEN, "the token was replaced or the client deleted");
		}
	}

	/** Closes every client with 1012: the server restarts, so the clients come back by themselves. */
	@Override
	public synchronized void stop() {
		running = false;
		stopped = true;
		if (revoking != null) {
			revoking.dispose();
			revoking = null;
		}
		if (!clients.isEmpty()) {
			LOG.info("Closing {} client connections: the server stops", clients.size());
		}
		clients.values().forEach(present -> closeForStop(present.connection()));
	}

	private void closeForStop(Connection connection) {
		if (goingAway) {
			connection.closeWith(LinkRefusal.GOING_AWAY, "the server updates");
		}
		else {
			connection.closeWith(LinkRefusal.SERVICE_RESTART, "the server restarts");
		}
	}

	@Override
	public synchronized void maintenance(String client, Maintenance message) {
		Present present = clients.get(client);
		told.put(client, message);
		if (present != null && present.connection().knows(Maintenance.SINCE_MINOR)) {
			present.connection().send(message);
		}
	}

	@Override
	public synchronized void maintenanceToAll(Maintenance message) {
		told.clear();
		if (message.phase() != Maintenance.Phase.CANCELLED) {
			clients.keySet().forEach(client -> told.put(client, message));
		}
		clients.values()
			.stream()
			.map(Present::connection)
			.filter(connection -> connection.knows(Maintenance.SINCE_MINOR))
			.forEach(connection -> connection.send(message));
	}

	@Override
	public synchronized void limits(String client, LimitsState state) {
		Present present = clients.get(client);
		if (present != null && present.connection().knows(LimitsCheck.SINCE_MINOR)) {
			present.connection().send(state);
		}
	}

	@Override
	public synchronized void goingAway() {
		goingAway = true;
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

	/** The engines a client reported, with the processor it runs on, or {@code null} when unknown (F46). */
	synchronized void engines(Connection connection, List<EngineDescription> engines, Limits limits,
			Lowering lowering, String processor) {
		Present present = clients.get(connection.client());
		if (present != null && present.connection() == connection) {
			List<Player> players = engines.stream().map(engine -> connection.player(engine, processor)).toList();
			clients.put(connection.client(),
					new Present(connection, players, limits, lowering, present.software(), present.connectedAt()));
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

	/**
	 * A connected client; {@code limits} is {@code null} until it has reported its engines, {@code lowering} is the
	 * pending lowering it announced with them (F44), if any, {@code software} {@code null} when its {@code hello} named none.
	 */
	private record Present(Connection connection, List<Player> players, Limits limits, Lowering lowering,
			String software, Instant connectedAt) {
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

		@Override
		public Optional<Lowering> lowering(String client) {
			return Optional.ofNullable(present.get(client)).map(Present::lowering);
		}

		@Override
		public Optional<ClientInfo> info(String client) {
			return Optional.ofNullable(present.get(client))
				.map(found -> new ClientInfo(found.connectedAt(), found.software(), found.connection().protocol()));
		}
	}
}
