package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Hold;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.SeatMessage;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.game.Features;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.game.Seat;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.socket.CloseStatus;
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

	/** The longest display name of an engine (F23). */
	static final int MAX_DISPLAY_NAME = 40;

	/** A tournament format as the server names it, such as {@code round-robin}; the tournaments know which exist. */
	private static final Pattern FORMAT = Pattern.compile("[a-z][a-z-]{0,39}");

	private final String client;

	private final UUID clientId;

	private final Sinks.Many<Message> outbound;

	private final RoundTrips roundTrips;

	private final ClientRegistry registry;

	private final Sinks.Many<SeatMessage> inbound = Sinks.many().multicast().directBestEffort();

	private final Sinks.Empty<Void> closed = Sinks.empty();

	/** Completes with the first round trip measured (F53). */
	private final Sinks.Empty<Void> measured = Sinks.empty();

	private final Sinks.One<CloseStatus> closing = Sinks.one();

	private final Set<SeatKey> seats = ConcurrentHashMap.newKeySet();

	private final int maxEngines;

	/** The protocol version the client sent in its {@code hello}. */
	private final Version protocol;

	Connection(String client, UUID clientId, Sinks.Many<Message> outbound, RoundTrips roundTrips,
			ClientRegistry registry, int maxEngines) {
		this(client, clientId, outbound, roundTrips, registry, maxEngines, Version.current());
	}

	Connection(String client, UUID clientId, Sinks.Many<Message> outbound, RoundTrips roundTrips,
			ClientRegistry registry, int maxEngines, Version protocol) {
		this.protocol = protocol;
		this.client = client;
		this.clientId = clientId;
		this.outbound = outbound;
		this.roundTrips = roundTrips;
		this.registry = registry;
		this.maxEngines = maxEngines;
	}

	String client() {
		return client;
	}

	/** The protocol version the client speaks, as {@code major.minor} (F43). */
	String protocol() {
		return protocol.major() + "." + protocol.minor();
	}

	/** The client's id in the database, or {@code null} in yolo mode. */
	UUID clientId() {
		return clientId;
	}

	/** Whether the client speaks at least protocol {@code 0.minor}, or a later major version. */
	boolean knows(int minor) {
		return protocol.major() > 0 || protocol.minor() >= minor;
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
			case Engines engines -> registry.engines(this, checked(engines.engines()), checked(engines.limits()),
					checked(engines.lowering()), processor(engines.processor()));
			case Pong pong -> {
				if (roundTrips.answered(pong.nonce(), at)) {
					measured.tryEmitEmpty();
				}
				else {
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

	/** Asks for the WebSocket to be closed with this code and reason, as by {@link LinkRefusal}. */
	void closeWith(int code, String reason) {
		closing.tryEmitValue(new LinkRefusal(code, reason).status());
	}

	/** The close status asked for with {@link #closeWith}, once asked. */
	Mono<CloseStatus> closeRequested() {
		return closing.asMono();
	}

	Player player(EngineDescription engine) {
		return player(engine, null);
	}

	/** The player of an engine of this client, whose processor is {@code processor} or unknown (F46). */
	Player player(EngineDescription engine, String processor) {
		return new ConnectedEngine(this, engine, processor);
	}

	private void toSeat(SeatMessage message) {
		if (!seats.contains(new SeatKey(message.gameId(), message.color()))) {
			LOG.warn("Client {} sent {} for a seat it does not hold; ignored", client, message);
			return;
		}
		inbound.tryEmitNext(message);
	}

	private List<EngineDescription> checked(List<EngineDescription> engines) {
		if (engines.isEmpty() || engines.size() > maxEngines) {
			throw new LinkRefusal(LinkRefusal.INVALID_ENGINES,
					"a client reports 1 to " + maxEngines + " engines, not " + engines.size());
		}
		Set<String> names = new HashSet<>();
		Set<String> shown = new HashSet<>();
		for (EngineDescription engine : engines) {
			if (engine == null || !printable(engine.name()) || engine.name().isBlank()) {
				throw new LinkRefusal(LinkRefusal.MALFORMED, "engine names must be printable and not blank");
			}
			if (engine.name().contains("/")) {
				throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "the engine name " + engine.name() + " contains /");
			}
			if (!names.add(engine.name())) {
				throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "the engine name " + engine.name() + " is reported twice");
			}
			if (engine.idName() != null && !printable(engine.idName())
					|| engine.idAuthor() != null && !printable(engine.idAuthor())) {
				throw new LinkRefusal(LinkRefusal.MALFORMED, "engine ids must be printable");
			}
			if (engine.displayName() != null && (!printable(engine.displayName()) || engine.displayName().isBlank()
					|| engine.displayName().length() > MAX_DISPLAY_NAME)) {
				throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "the display name of " + engine.name()
						+ " must be printable, not blank and at most " + MAX_DISPLAY_NAME + " characters");
			}
			if (engine.displayName() != null && !shown.add(engine.displayName().strip().toLowerCase(Locale.ROOT))) {
				throw new LinkRefusal(LinkRefusal.INVALID_ENGINES,
						"the display name " + engine.displayName() + " is reported twice");
			}
			if (engine.footprint() == null || !engine.footprint().valid()) {
				throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "the footprint of " + engine.name() + " is "
						+ (engine.footprint() == null ? "missing" : "out of range: " + engine.footprint().threads()
								+ " threads, " + engine.footprint().memoryMb() + " MB")
						+ " (1 to " + Footprint.MAX_THREADS + " threads, 1 MB to 16 TB)");
			}
			if (engine.autoJoin() != null) {
				Optional<String> problem = engine.autoJoin().problem()
					.or(() -> engine.autoJoin().formats() == null ? Optional.empty()
							: engine.autoJoin().formats().stream().filter(format -> !FORMAT.matcher(format).matches())
								.findFirst().map(format -> "autoJoin.formats: not a format name: " + format));
				if (problem.isPresent()) {
					throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, engine.name() + ": " + problem.get());
				}
			}
		}
		return engines;
	}

	private static Limits checked(Limits limits) {
		if (limits == null) {
			throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "limits missing");
		}
		if (!limits.valid()) {
			throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "limits out of range: " + limits.threads() + " threads, "
					+ limits.memoryMb() + " MB, auto-join " + limits.autoJoinPercent() + " % (1 to "
					+ Footprint.MAX_THREADS + " threads, 1 MB to 16 TB, 0 to 100 %)");
		}
		return limits;
	}

	/**
	 * A lowering announced with the engines (F44): its limits in range, after the games or after the tournaments;
	 * the server works out which tournaments it waits for.
	 */
	private static Lowering checked(Lowering lowering) {
		if (lowering == null) {
			return null;
		}
		if (lowering.when() == null || lowering.when() == Lowering.When.NOW) {
			throw new LinkRefusal(LinkRefusal.INVALID_ENGINES, "a pending lowering is after-games or after-tournaments");
		}
		Limits limits = checked(lowering.limits());
		return new Lowering(limits, lowering.when());
	}

	/**
	 * The processor a client names (F46), or {@code null} for none or for a name that is blank or not
	 * {@link #printable(String)}: an unknown processor, not a reason to refuse the client.
	 */
	static String processor(String processor) {
		return processor == null || processor.isBlank() || !printable(processor.strip()) ? null : processor.strip();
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

	private record ConnectedEngine(Connection connection, EngineDescription engine, String processor)
			implements Player {

		@Override
		public String client() {
			return connection.client;
		}

		@Override
		public Features features() {
			return new Features(processor, engine.threads(), engine.hashMb());
		}

		@Override
		public Seat seat(UUID gameId, Color color) {
			return connection.seat(gameId, color);
		}

		@Override
		public boolean knowsVariants() {
			return connection.protocol.major() > 0 || connection.protocol.minor() >= Variant.SINCE_MINOR;
		}

		@Override
		public boolean knowsTimeControls() {
			return connection.knows(TimeControl.SINCE_MINOR);
		}
	}

	/**
	 * The message as this client can read it: a client older than protocol 0.9 does not know the termination
	 * {@code adjudication} (F15) and gets {@code normal} with the same reason; one older than 0.14 does not know
	 * {@code hold} (F24) and gets {@code stop}, which ends its pondering.
	 */
	SeatMessage readable(SeatMessage message) {
		if (message instanceof Hold hold && protocol.major() == 0 && protocol.minor() < Hold.SINCE_MINOR) {
			return new Stop(hold.gameId(), hold.color());
		}
		if (message instanceof End end && end.termination() == Termination.ADJUDICATION && protocol.major() == 0
				&& protocol.minor() < Termination.ADJUDICATION_SINCE_MINOR) {
			return new End(end.gameId(), end.color(), end.result(), Termination.NORMAL, end.reason());
		}
		return message;
	}

	private record ConnectionSeat(Connection connection, SeatKey key) implements Seat {

		@Override
		public Mono<Void> send(SeatMessage message) {
			return Mono.fromRunnable(() -> connection.send(connection.readable(message)));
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

		@Override
		public Mono<Void> measured() {
			return connection.measured.asMono();
		}
	}
}
