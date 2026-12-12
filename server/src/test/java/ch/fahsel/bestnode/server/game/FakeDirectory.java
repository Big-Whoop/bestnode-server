package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Limits;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/** A lobby the test changes: clients connect with their players and leave. */
final class FakeDirectory implements PlayerDirectory {

	private final Map<String, List<Player>> clients = new LinkedHashMap<>();

	private final Sinks.Many<Lobby> lobbies = Sinks.many().replay().latest();

	FakeDirectory() {
		publish();
	}

	@Override
	public Flux<Lobby> lobby() {
		return lobbies.asFlux();
	}

	@Override
	public Set<String> configuredClients() {
		return Set.of();
	}

	synchronized void connect(Player player) {
		clients.put(player.client(), List.of(player));
		publish();
	}

	synchronized void leave(String client) {
		clients.remove(client);
		publish();
	}

	private void publish() {
		Map<String, List<Player>> snapshot = Map.copyOf(clients);
		lobbies.tryEmitNext(new Lobby() {

			@Override
			public Set<String> clients() {
				return snapshot.keySet();
			}

			@Override
			public List<Player> players(String client) {
				return snapshot.getOrDefault(client, List.of());
			}

			@Override
			public Optional<Limits> limits(String client) {
				return snapshot.containsKey(client) ? Optional.of(Limits.ONE_GAME) : Optional.empty();
			}
		});
	}
}
