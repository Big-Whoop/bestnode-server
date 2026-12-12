package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Version;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.function.Tuple2;

/**
 * The WebSocket endpoint of the clients: sign-in with {@code hello}, then pings and the client's messages.
 * A refusal closes the WebSocket with a code from {@link LinkRefusal}.
 */
@Component
class ClientSocketHandler implements WebSocketHandler {

	private static final Logger LOG = LoggerFactory.getLogger(ClientSocketHandler.class);

	private static final String SOFTWARE = "bestnode-server";

	private final LinkProperties properties;

	private final ClientsProperties clients;

	private final ClientRegistry registry;

	private final MessageCodec codec;

	ClientSocketHandler(LinkProperties properties, ClientsProperties clients, ClientRegistry registry,
			MessageCodec codec) {
		this.properties = properties;
		this.clients = clients;
		this.registry = registry;
		this.codec = codec;
	}

	@Override
	public Mono<Void> handle(WebSocketSession session) {
		return Mono.defer(() -> {
			Sinks.Many<Message> outbound = Sinks.many().unicast().onBackpressureBuffer();
			AtomicReference<Connection> signedIn = new AtomicReference<>();
			Sinks.One<Connection> connected = Sinks.one();
			Sinks.Empty<Void> ended = Sinks.empty();
			Mono<Void> sending = session
				.send(outbound.asFlux().map(message -> session.textMessage(codec.encode(message))));
			// Text first: a frame's buffer is released once the frame has passed.
			Mono<Void> receiving = session.receive()
				.map(WebSocketMessage::getPayloadAsText)
				.timestamp()
				.concatMap(frame -> Mono.<Void>fromRunnable(() -> {
					Message message = codec.decode(frame.getT2());
					Connection connection = signedIn.get();
					if (connection == null) {
						connection = signIn(message, outbound);
						signedIn.set(connection);
						connection.send(new Hello(Version.current(), SOFTWARE, null, null));
						connected.tryEmitValue(connection);
					}
					else {
						connection.receive(message, frame.getT1());
					}
				}).onErrorResume(LinkRefusal.class, refusal -> refuse(session, refusal)))
				.then()
				.onErrorResume(LinkRefusal.class, refusal -> Mono.empty())
				.doFinally(signal -> {
					Connection connection = signedIn.get();
					if (connection != null) {
						registry.unregister(connection);
						connection.close();
						LOG.info("Client {} disconnected ({})", connection.client(), signal);
					}
					else {
						// Nobody else emits before sign-in.
						outbound.tryEmitComplete();
					}
					ended.tryEmitEmpty();
				});
			Mono<Void> helloTimer = Mono.delay(properties.helloTimeout())
				.filter(tick -> signedIn.get() == null)
				.flatMap(tick -> refuse(session, new LinkRefusal(LinkRefusal.MALFORMED,
						"no hello within " + properties.helloTimeout().toMillis() + " ms")))
				.onErrorResume(LinkRefusal.class, refusal -> Mono.empty())
				.takeUntilOther(ended.asMono());
			Mono<Void> pinging = connected.asMono()
				.flatMapMany(this::pings)
				.takeUntilOther(ended.asMono())
				.then();
			// A replaced connection, or every connection when the server stops (F06).
			Mono<Void> closing = connected.asMono()
				.flatMap(Connection::closeRequested)
				.flatMap(status -> {
					LOG.info("Closing the connection {}: {} {}", session.getId(), status.getCode(), status.getReason());
					return session.close(status);
				})
				.takeUntilOther(ended.asMono());
			return Mono.when(sending, receiving, helloTimer, pinging, closing);
		});
	}

	/**
	 * Closes with the refusal's code, then fails, so that the frames stop. The close goes first: cancelling
	 * the inbound frames would make Reactor Netty close without a code.
	 */
	private static Mono<Void> refuse(WebSocketSession session, LinkRefusal refusal) {
		LOG.info("Closing the connection {}: {}", session.getId(), refusal.getMessage());
		return session.close(refusal.status()).then(Mono.error(refusal));
	}

	private Flux<Long> pings(Connection connection) {
		return Flux.interval(Duration.ZERO, properties.pingInterval())
			.timestamp()
			.doOnNext(tick -> {
				connection.roundTrips().sent(tick.getT2(), tick.getT1());
				connection.send(new Ping(tick.getT2()));
			})
			.map(Tuple2::getT2)
			.takeUntilOther(connection.gone());
	}

	/** The client's name: from its token, or on an open server from {@code hello.name}. */
	private String identify(Hello hello) {
		if (hello.token() != null) {
			return clients.clientWithToken(hello.token())
				.orElseThrow(() -> new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "unknown token"));
		}
		if (!properties.open()) {
			throw new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "this server needs a token");
		}
		String name = hello.name();
		if (name == null || name.isBlank() || !Connection.printable(name) || name.contains("/")) {
			throw new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "a name of at most 100 printable characters without / is needed");
		}
		if (clients.has(name)) {
			throw new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "the name " + name + " needs its token");
		}
		return name;
	}

	private Connection signIn(Message first, Sinks.Many<Message> outbound) {
		if (!(first instanceof Hello hello)) {
			throw new LinkRefusal(LinkRefusal.MALFORMED, "the first message must be hello");
		}
		if (hello.protocol() == null || !ProtocolVersion.isCompatible(hello.protocol().major())) {
			throw new LinkRefusal(LinkRefusal.INCOMPATIBLE_VERSION, "protocol major version "
					+ (hello.protocol() == null ? "missing" : hello.protocol().major()) + ", server speaks "
					+ ProtocolVersion.MAJOR);
		}
		String client = identify(hello);
		var connection = new Connection(client, outbound, new RoundTrips(properties.rttSamples()), registry,
				properties.maxEnginesPerClient());
		registry.register(connection);
		LOG.info("Client {} connected with {}, protocol {}.{}", client, hello.software(), hello.protocol().major(),
				hello.protocol().minor());
		return connection;
	}
}
