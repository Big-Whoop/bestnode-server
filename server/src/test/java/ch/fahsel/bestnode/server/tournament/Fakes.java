package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.Seat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Players and lobbies for the tournament tests. */
final class Fakes {

	/** What a test engine uses per game (F22): one thread and 100 MB. */
	static final Footprint FOOTPRINT = new Footprint(1, 100);

	/** Limits for one game of a test engine at a time, as before F09; two of its engines cannot meet. */
	static final Limits ONE_GAME = limits(1, 1);

	private Fakes() {
	}

	/**
	 * Hard limits that carry what loaded and busy engines carried before F22, for engines with {@link #FOOTPRINT}:
	 * {@code busy} threads and {@code loaded} × 100 MB, all of it for auto-join.
	 */
	static Limits limits(int loaded, int busy) {
		return new Limits(busy, loaded * FOOTPRINT.memoryMb(), 100);
	}

	/** An engine with MultiPV up to {@code multiPvMax} (none if 0) and, if {@code ponder}, the Ponder option. */
	static EngineDescription engine(String idName, int multiPvMax, boolean ponder) {
		return engine("engine", idName, multiPvMax, ponder);
	}

	/** An engine named {@code name} in its client's configuration. */
	static EngineDescription engine(String name, String idName, int multiPvMax, boolean ponder) {
		List<UciOption> options = new ArrayList<>();
		options.add(new UciOption.Spin("Hash", 16, 1, 1024));
		if (multiPvMax > 0) {
			options.add(new UciOption.Spin("MultiPV", 1, 1, multiPvMax));
		}
		if (ponder) {
			options.add(new UciOption.Check("Ponder", false));
		}
		return new EngineDescription(name, idName, "tests", options).withFootprint(FOOTPRINT);
	}

	/** An engine with the UCI_Chess960 option, MultiPV up to 500 and Ponder (F14). */
	static EngineDescription chess960Engine(String idName) {
		List<UciOption> options = new ArrayList<>(engine(idName, 500, true).options());
		options.add(new UciOption.Check("UCI_Chess960", false));
		return new EngineDescription("engine", idName, "tests", options).withFootprint(FOOTPRINT);
	}

	/** An engine of a client that speaks a protocol older than 0.8, which knows no variants (F14). */
	record OldClientPlayer(String client, EngineDescription engine) implements Player {

		@Override
		public Seat seat(UUID gameId, Color color) {
			throw new UnsupportedOperationException("the tournament tests play no games");
		}

		@Override
		public boolean knowsVariants() {
			return false;
		}

		@Override
		public boolean knowsTimeControls() {
			return false;
		}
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

		private final Map<String, Present> present = new HashMap<>();

		private final Map<String, String> protocols = new HashMap<>();

		private int connections;

		/** A client with one engine, as before F09: one game at a time. */
		Clients connect(String client, EngineDescription engine) {
			return connect(client, ONE_GAME, engine);
		}

		/** A client with several engines and its limits, on a new connection. */
		Clients connect(String client, Limits limits, EngineDescription... engines) {
			return connect(client, limits, null, engines);
		}

		/** A client with several engines, its limits and the lowering it continues (F44), on a new connection. */
		Clients connect(String client, Limits limits, Lowering lowering, EngineDescription... engines) {
			int connection = ++connections;
			List<Player> players = new ArrayList<>();
			for (EngineDescription engine : engines) {
				players.add(new FakePlayer(client, engine, connection));
			}
			present.put(client, new Present(List.copyOf(players), limits, lowering));
			return this;
		}

		/** A client with one engine that speaks a protocol older than 0.8 (F14). */
		Clients connectOld(String client, EngineDescription engine) {
			++connections;
			present.put(client, new Present(List.of(new OldClientPlayer(client, engine)), ONE_GAME, null));
			return this;
		}

		Clients connect(String... clients) {
			for (String client : clients) {
				connect(client, engine(client + " 1.0", 500, true));
			}
			return this;
		}

		/** A client that is signed in and has not reported its engines yet. */
		Clients signIn(String client) {
			++connections;
			present.put(client, new Present(List.of(), null, null));
			return this;
		}

		/** The protocol version the client speaks (F53), until it is said otherwise. */
		Clients speaks(String client, String protocol) {
			protocols.put(client, protocol);
			return this;
		}

		Clients disconnect(String client) {
			present.remove(client);
			return this;
		}

		Lobby lobby() {
			Map<String, Present> copy = Map.copyOf(present);
			Map<String, String> speaking = Map.copyOf(protocols);
			return new Lobby() {

				@Override
				public Optional<ClientInfo> info(String client) {
					return Optional.ofNullable(copy.get(client))
						.map(found -> new ClientInfo(Instant.EPOCH, null, speaking.getOrDefault(client, "0.18")));
				}

				@Override
				public Set<String> clients() {
					return copy.keySet();
				}

				@Override
				public List<Player> players(String client) {
					Present found = copy.get(client);
					return found == null ? List.of() : found.players();
				}

				@Override
				public Optional<Limits> limits(String client) {
					return Optional.ofNullable(copy.get(client)).map(Present::limits);
				}

				@Override
				public Optional<Lowering> lowering(String client) {
					return Optional.ofNullable(copy.get(client)).map(Present::lowering);
				}
			};
		}

		private record Present(List<Player> players, Limits limits, Lowering lowering) {
		}
	}
}
