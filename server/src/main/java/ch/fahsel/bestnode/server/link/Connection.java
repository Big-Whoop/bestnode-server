package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.SeatMessage;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.Seat;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * One signed-in client: its outbound messages, the seats it holds and its round trips. Created per
 * WebSocket session by {@link ClientSocketHandler}, so its state lives as long as the session's subscription.
 */
final class Connection {

	private static final Logger LOG = LoggerFactory.getLogger(Connection.class);

	private static final int MAX_NAME = 100;

	private final String client;

	private final Sinks.Many<Message> outbound;

	private final RoundTrips roundTrips;

	private final ClientRegistry registry;

	private final Sinks.Many<SeatMessage> inbound = Sinks.many().multicast().directBestEffort();

	private final Sinks.Empty<Void> closed = Sinks.empty();

	private final Set<SeatKey> seats = ConcurrentHashMap.newKeySet();

	Connection(String client, Sinks.Many<Message> outbound, RoundTrips roundTrips, ClientRegistry registry) {
		this.client = client;
		this.outbound = outbound;
		this.roundTrips = roundTrips;
		this.registry = registry;
	}

	String client() {
		return client;
	}

	RoundTrips roundTrips() {
		return roundTrips;
	}

	/** Sends a message; serialized, because pings and games send from different threads. */
	synchronized void send(Message message) {
		outbound.tryEmitNext(message);
		if (message instanceof End end) {
			seats.remove(new SeatKey(end.gameId(), end.color()));
		}
	}

	/** Handles a message from the client that arrived at {@code at}; called on the session's thread only. */
	void receive(Message message, long at) {
		switch (message) {
			case Engines engines -> registry.engines(this, checked(engines.engines()));
			case Pong pong -> {
				if (!roundTrips.answered(pong.nonce(), at)) {
					LOG.debug("Client {} answered an unknown ping {}", client, pong.nonce());
				}
			}
			case Ready ready -> toSeat(ready);
			case Info info -> toSeat(info);
			case BestMove bestMove -> toSeat(bestMove);
			case End end -> toSeat(end);
			default -> throw new LinkRefusal(LinkRefusal.MALFORMED,
					"unexpected message from a client: " + message.getClass().getSimpleName().toLowerCase());
		}
	}

	/** Ends the connection's seats, its timers and its outbound messages; serialized with {@link #send}. */
	synchronized void close() {
		outbound.tryEmitComplete();
		inbound.tryEmitComplete();
		closed.tryEmitEmpty();
	}

	Mono<Void> gone() {
		return closed.asMono();
	}

	Player player(EngineDescription engine) {
		return new ConnectedEngine(this, engine);
	}

	private void toSeat(SeatMessage message) {
		if (!seats.contains(new SeatKey(message.gameId(), message.color()))) {
			LOG.warn("Client {} sent {} for a seat it does not hold; ignored", client, message);
			return;
		}
		inbound.tryEmitNext(message);
	}

	private static List<EngineDescription> checked(List<EngineDescription> engines) {
		if (engines.size() != 1) {
			throw new LinkRefusal(LinkRefusal.ONE_ENGINE_PER_CLIENT,
					"a client reports exactly one engine, not " + engines.size());
		}
		Set<String> names = new HashSet<>();
		for (EngineDescription engine : engines) {
			if (engine == null || !printable(engine.name()) || engine.name().isBlank() || !names.add(engine.name())) {
				throw new LinkRefusal(LinkRefusal.MALFORMED, "engine names must be unique, printable and not blank");
			}
			if (engine.idName() != null && !printable(engine.idName())
					|| engine.idAuthor() != null && !printable(engine.idAuthor())) {
				throw new LinkRefusal(LinkRefusal.MALFORMED, "engine ids must be printable");
			}
		}
		return engines;
	}

	/** At most 100 characters without control characters: names go into logs and PGN. */
	static boolean printable(String text) {
		return text != null && text.length() <= MAX_NAME && text.chars().noneMatch(Character::isISOControl);
	}

	private Seat seat(UUID gameId, Color color) {
		var key = new SeatKey(gameId, color);
		seats.add(key);
		return new ConnectionSeat(this, key);
	}

	private record SeatKey(UUID gameId, Color color) {
	}

	private record ConnectedEngine(Connection connection, EngineDescription engine) implements Player {

		@Override
		public String client() {
			return connection.client;
		}

		@Override
		public Seat seat(UUID gameId, Color color) {
			return connection.seat(gameId, color);
		}
	}

	private record ConnectionSeat(Connection connection, SeatKey key) implements Seat {

		@Override
		public Mono<Void> send(SeatMessage message) {
			return Mono.fromRunnable(() -> connection.send(message));
		}

		@Override
		public Flux<SeatMessage> messages() {
			// Buffered per seat, so that a burst of info never drops a bestmove.
			return connection.inbound.asFlux()
				.filter(message -> message.gameId().equals(key.gameId()) && message.color() == key.color())
				.onBackpressureBuffer();
		}

		@Override
		public Mono<Void> gone() {
			return connection.gone();
		}

		@Override
		public long roundTripMillis() {
			return connection.roundTrips.median();
		}
	}
}
