package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * The signed-in clients and the engines they reported. Every change publishes an immutable {@link Lobby};
 * changes are serialized, so that the sink is never emitted to concurrently.
 */
@Component
class ClientRegistry implements PlayerDirectory {

	private final Map<String, Present> clients = new HashMap<>();

	private final Sinks.Many<Lobby> lobbies = Sinks.many().replay().latest();

	ClientRegistry() {
		publish();
	}

	@Override
	public Flux<Lobby> lobby() {
		return lobbies.asFlux();
	}

	/** Adds a client; false if a client of that name is already connected. */
	synchronized boolean register(Connection connection) {
		if (clients.containsKey(connection.client())) {
			return false;
		}
		clients.put(connection.client(), new Present(connection, List.of()));
		publish();
		return true;
	}

	synchronized void engines(Connection connection, List<EngineDescription> engines) {
		Present present = clients.get(connection.client());
		if (present != null && present.connection() == connection) {
			clients.put(connection.client(), new Present(connection, List.copyOf(engines)));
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

	private record Present(Connection connection, List<EngineDescription> engines) {
	}

	private record Snapshot(Map<String, Present> clients) implements Lobby {

		@Override
		public boolean connected(String client) {
			return clients.containsKey(client);
		}

		@Override
		public Optional<Player> player(String client, String engine) {
			return Optional.ofNullable(clients.get(client))
				.flatMap(present -> present.engines()
					.stream()
					.filter(description -> description.name().equals(engine))
					.findFirst()
					.map(description -> present.connection().player(description)));
		}
	}
}
