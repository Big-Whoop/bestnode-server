package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.Seat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Players and lobbies for the tournament tests. */
final class Fakes {

	private Fakes() {
	}

	/** An engine with MultiPV up to {@code multiPvMax} (none if 0) and, if {@code ponder}, the Ponder option. */
	static EngineDescription engine(String idName, int multiPvMax, boolean ponder) {
		List<UciOption> options = new ArrayList<>();
		options.add(new UciOption.Spin("Hash", 16, 1, 1024));
		if (multiPvMax > 0) {
			options.add(new UciOption.Spin("MultiPV", 1, 1, multiPvMax));
		}
		if (ponder) {
			options.add(new UciOption.Check("Ponder", false));
		}
		return new EngineDescription("engine", idName, "tests", options);
	}

	/** A connected client with an engine; {@code connection} tells two connections of one client apart. */
	record FakePlayer(String client, EngineDescription engine, int connection) implements Player {

		@Override
		public Seat seat(UUID gameId, Color color) {
			throw new UnsupportedOperationException("the tournament tests play no games");
		}
	}

	/** A lobby built up in steps. */
	static final class Clients {

		private final Map<String, Player> players = new HashMap<>();

		private int connections;

		Clients connect(String client, EngineDescription engine) {
			players.put(client, new FakePlayer(client, engine, ++connections));
			return this;
		}

		Clients connect(String... clients) {
			for (String client : clients) {
				connect(client, engine(client + " 1.0", 500, true));
			}
			return this;
		}

		Clients disconnect(String client) {
			players.remove(client);
			return this;
		}

		Lobby lobby() {
			Map<String, Player> copy = Map.copyOf(players);
			return new Lobby() {
				@Override
				public Set<String> clients() {
					return copy.keySet();
				}

				@Override
				public Optional<Player> player(String client) {
					return Optional.ofNullable(copy.get(client));
				}
			};
		}
	}
}
