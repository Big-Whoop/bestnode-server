package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.LimitsChange;
import ch.fahsel.bestnode.protocol.LimitsCheck;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.AccountProperties;
import ch.fahsel.bestnode.server.account.ClientAccounts;
import ch.fahsel.bestnode.server.game.LimitsDesk;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.info.BuildProperties;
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

	private final ClientAccounts clients;

	private final AccountProperties accounts;

	private final ClientRegistry registry;

	private final MessageCodec codec;

	/** Answers the limits questions and changes of connected clients (F44). */
	private final LimitsDesk desk;

	/** What the server tells in its {@code hello}: {@code bestnode-server 0.10.0} (F28). */
	private final String software;

	ClientSocketHandler(LinkProperties properties, ClientAccounts clients, AccountProperties accounts,
			ClientRegistry registry, MessageCodec codec, LimitsDesk desk, Optional<BuildProperties> build) {
		this.desk = desk;
		this.software = build.map(info -> SOFTWARE + " " + info.getVersion()).orElse(SOFTWARE);
		this.properties = properties;
		this.clients = clients;
		this.accounts = accounts;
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
				.concatMap(frame -> Mono.defer(() -> {
					Message message = codec.decode(frame.getT2());
					Connection connection = signedIn.get();
					if (connection == null) {
						return signIn(message, outbound).flatMap(signed -> {
							signedIn.set(signed);
							// the name the client plays under, username/client (F05)
							signed.send(new Hello(Version.current(), software, signed.client(), null));
							connected.tryEmitValue(signed);
							return seen(signed, null);
						});
					}
					if (message instanceof LimitsCheck || message instanceof LimitsChange) {
						return limits(connection, message);
					}
					connection.receive(message, frame.getT1());
					return message instanceof Engines engines ? seen(connection, engines.engines()) : Mono.<Void>empty();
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
	 * A client asks what changing its limits costs, or changes them (F44); the answer goes back to it. A client that
	 * has not reported its engines yet has no limits to change.
	 */
	private Mono<Void> limits(Connection connection, Message request) {
		if (!connection.knows(LimitsCheck.SINCE_MINOR)) {
			return Mono.error(new LinkRefusal(LinkRefusal.MALFORMED, "limits can change while connected from protocol 0."
					+ LimitsCheck.SINCE_MINOR));
		}
		return desk.limits(connection.client(), request).doOnNext(connection::send).then();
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

	/**
	 * The client: by its token, as {@code username/client}; in yolo mode by {@code hello.name} alone, as
	 * {@code yolo/name} (F05).
	 */
	private Mono<Identity> identify(Hello hello) {
		if (accounts.yolo()) {
			if (hello.token() != null) {
				return Mono.error(new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "this server runs in yolo mode and has no tokens"));
			}
			String name = hello.name();
			if (name == null || name.isBlank() || !Connection.printable(name) || name.contains("/")) {
				return Mono.error(new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN,
						"a name of at most 100 printable characters without / is needed"));
			}
			return Mono.just(new Identity(null, Account.YOLO.username() + "/" + name));
		}
		if (hello.token() == null || hello.token().isBlank()) {
			return Mono.error(new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "this server needs a token"));
		}
		return clients.byToken(hello.token())
			.filter(client -> !client.refused())
			.map(client -> new Identity(client.id(), client.name()))
			.switchIfEmpty(Mono.error(new LinkRefusal(LinkRefusal.UNKNOWN_TOKEN, "unknown token")));
	}

	/** Notes that the client connected or reported its engines; a failure only costs the note. */
	private Mono<Void> seen(Connection connection, Object engines) {
		if (connection.clientId() == null) {
			return Mono.empty();
		}
		return clients.seen(connection.clientId(), engines).onErrorResume(error -> {
			LOG.warn("Could not note that client {} was seen: {}", connection.client(), error.getMessage());
			return Mono.empty();
		});
	}

	private Mono<Connection> signIn(Message first, Sinks.Many<Message> outbound) {
		if (!(first instanceof Hello hello)) {
			return Mono.error(new LinkRefusal(LinkRefusal.MALFORMED, "the first message must be hello"));
		}
		if (hello.protocol() == null || !ProtocolVersion.isCompatible(hello.protocol().major())) {
			return Mono.error(new LinkRefusal(LinkRefusal.INCOMPATIBLE_VERSION, "protocol major version "
					+ (hello.protocol() == null ? "missing" : hello.protocol().major()) + ", server speaks "
					+ ProtocolVersion.MAJOR));
		}
		Version minimum = properties.minimum();
		if (hello.protocol().major() == minimum.major() && hello.protocol().minor() < minimum.minor()) {
			// at least the hard limits and measured footprints (F22, ADR 0035), or what the operator asks for (F27)
			LOG.info("Refused a client with protocol {}.{}: this server needs {}.{}", hello.protocol().major(),
					hello.protocol().minor(), minimum.major(), minimum.minor());
			return Mono.error(new LinkRefusal(LinkRefusal.INCOMPATIBLE_VERSION, "update the client: this server needs "
					+ "protocol " + minimum.major() + "." + minimum.minor()));
		}
		return identify(hello).map(identity -> {
			var connection = new Connection(identity.client(), identity.clientId(), outbound,
					new RoundTrips(properties.rttSamples()), registry, properties.maxEnginesPerClient(), hello.protocol());
			registry.register(connection, hello.software());
			LOG.info("Client {} connected with {}, protocol {}.{}", identity.client(), hello.software(),
					hello.protocol().major(), hello.protocol().minor());
			return connection;
		});
	}

	/**
	 * Who connected.
	 *
	 * @param clientId the client's id, or {@code null} in yolo mode
	 * @param client {@code username/client}
	 */
	private record Identity(UUID clientId, String client) {
	}
}
