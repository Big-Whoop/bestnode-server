package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.server.game.SiteProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The users' clients and their tokens (F05): created by hand on the account page or through a device authorization
 * (RFC 8628) that the user approves in the browser. Tokens are {@code bn_} and 32 random bytes, stored as SHA-256 with
 * their last four characters.
 */
@Service
public class ClientAccounts {

	private static final Logger LOG = LoggerFactory.getLogger(ClientAccounts.class);

	static final Duration AUTHORIZATION_VALID = Duration.ofMinutes(15);

	static final Duration POLL_INTERVAL = Duration.ofSeconds(5);

	static final int MAX_PENDING = 1000;

	static final int MAX_AUTHORIZATIONS_PER_IP = 10;

	static final int MAX_NAME = 100;

	private final ClientStore store;

	private final ClientRevocations revocations;

	private final ClientUse use;

	/** Codes that match nothing a user may try within the window. */
	static final int MAX_WRONG_CODES = 10;

	static final Duration WRONG_CODES_WINDOW = Duration.ofMinutes(15);

	private final Throttle throttle;

	private final AccountProperties properties;

	private final SiteProperties site;

	private final JsonMapper json;

	ClientAccounts(ClientStore store, ClientRevocations revocations, ClientUse use, Throttle throttle,
			AccountProperties properties, SiteProperties site, JsonMapper json) {
		this.store = store;
		this.revocations = revocations;
		this.use = use;
		this.throttle = throttle;
		this.properties = properties;
		this.site = site;
		this.json = json;
	}

	// For link

	/** The client of a token, or empty for an unknown one. */
	public Mono<ClientIdentity> byToken(String token) {
		return store.byToken(Secrets.hash(token));
	}

	/** Notes that a client connected, or reported its engines. */
	public Mono<Void> seen(UUID clientId, Object engines) {
		return store.seen(clientId, Instant.now(), engines == null ? null : json.writeValueAsString(engines));
	}

	// The account page

	Mono<List<ClientView>> list(Account account) {
		return store.clients(account.id())
			.map(client -> new ClientView(client.name(), account.username() + "/" + client.name(), client.tokenHint(),
					client.createdAt(), client.lastSeenAt(),
					client.lastEngines() == null ? null : json.readValue(client.lastEngines(), JsonNode.class),
					client.machine()))
			.collectList();
	}

	/** Creates a client and answers its token, once. */
	Mono<NewToken> create(Account account, String name) {
		return checkedName(name).then(Mono.defer(() -> create(account.id(), account.username(), name.strip())));
	}

	private Mono<NewToken> create(UUID userId, String username, String name) {
		return store.count(userId).flatMap(count -> {
			if (count >= properties.maxClients()) {
				return Mono.error(Refusal.conflict("name", "server.clients.userHasAtMost", "maxClients", properties.maxClients()));
			}
			String token = Secrets.clientToken();
			return store.create(UUID.randomUUID(), userId, name, Secrets.hash(token), hint(token), Instant.now())
				.onErrorMap(DataIntegrityViolationException.class,
						error -> Refusal.conflict("name", "server.clients.youAlreadyHaveClient", "name", name))
				.doOnSuccess(done -> LOG.info("Client {}/{} created", username, name))
				.thenReturn(new NewToken(username + "/" + name, token));
		});
	}

	/** A new token for a client; the old one stops working and a client connected with it is closed. */
	Mono<NewToken> newToken(Account account, String name) {
		return store.client(account.id(), name)
			.switchIfEmpty(Mono.error(Refusal.notFound("server.clients.youHaveNoClient", "name", name)))
			.flatMap(client -> {
				String token = Secrets.clientToken();
				String qualified = account.username() + "/" + client.name();
				return store.replaceToken(client.id(), Secrets.hash(token), hint(token))
					.doOnSuccess(done -> {
						LOG.info("Client {} has a new token", qualified);
						revocations.revoke(qualified);
					})
					.thenReturn(new NewToken(qualified, token));
			});
	}

	Mono<Void> rename(Account account, String name, String newName) {
		return checkedName(newName).then(store.client(account.id(), name))
			.switchIfEmpty(Mono.error(Refusal.notFound("server.clients.youHaveNoClient", "name", name)))
			.flatMap(client -> unused(account, client).then(store.rename(client.id(), newName.strip()))
				.onErrorMap(DataIntegrityViolationException.class,
						error -> Refusal.conflict("name", "server.clients.youAlreadyHaveClient2", "newName", newName))
				.doOnSuccess(done -> revocations.renamed(account.username() + "/" + client.name())));
	}

	/** The longest description of a client's machine. */
	static final int MAX_MACHINE = 100;

	/** Sets what a client's machine is, for the rankings (F18 part 2); blank clears it. */
	Mono<Void> machine(Account account, String name, String machine) {
		String text = machine == null || machine.isBlank() ? null : machine.strip();
		if (text != null && text.length() > MAX_MACHINE) {
			return Mono.error(Refusal.invalid("machine", "server.clients.atMostCharacters", "max", MAX_MACHINE));
		}
		return store.client(account.id(), name)
			.switchIfEmpty(Mono.error(Refusal.notFound("server.clients.youHaveNoClient", "name", name)))
			.flatMap(client -> store.machine(client.id(), text));
	}

	Mono<Void> delete(Account account, String name) {
		return store.client(account.id(), name)
			.switchIfEmpty(Mono.error(Refusal.notFound("server.clients.youHaveNoClient", "name", name)))
			.flatMap(client -> unused(account, client).then(store.delete(client.id()))
				.doOnSuccess(done -> {
					LOG.info("Client {}/{} deleted", account.username(), client.name());
					revocations.revoke(account.username() + "/" + client.name());
				}));
	}

	private Mono<Void> unused(Account account, ClientStore.StoredClient client) {
		return use.inUse(account.username() + "/" + client.name())
			.flatMap(used -> used ? Mono.error(Refusal.conflict(null, "server.clients.clientPlaysHasEntry", "name", client.name())) : Mono.<Void>empty());
	}

	// Device authorization (RFC 8628)

	/** A client asks to be authorized: the codes, the link and how often to poll. */
	Mono<DeviceAuthorization> startAuthorization(String name, String software, String ip) {
		return Mono.defer(() -> {
			Instant now = Instant.now();
			throttle.attempt("device:ip:" + ip, MAX_AUTHORIZATIONS_PER_IP, Duration.ofHours(1), now);
			String proposed = name == null || validName(name.strip()) != null ? "client" : name.strip();
			String sw = software == null || software.isBlank() ? null
					: software.strip().substring(0, Math.min(100, software.strip().length()));
			if (sw != null && sw.chars().anyMatch(Character::isISOControl)) {
				return Mono.error(Refusal.invalid("software", "server.clients.printableCharacters"));
			}
			return store.deleteExpiredAuthorizations(now).then(store.countPending(now)).flatMap(pending -> {
				if (pending >= MAX_PENDING) {
					return Mono.error(new Refusal(503, null, "server.clients.tooManyClientsWait"));
				}
				// a new pair of codes on each try: a user code may already be taken by a pending authorization
				return Mono.defer(() -> {
					String deviceCode = Secrets.random();
					String userCode = Secrets.userCode();
					return store.createAuthorization(UUID.randomUUID(), Secrets.hash(deviceCode), userCode, proposed, sw,
							now.plus(AUTHORIZATION_VALID))
						.thenReturn(new DeviceAuthorization(deviceCode, userCode, site.link("/connect"),
								site.link("/connect?code=" + userCode), AUTHORIZATION_VALID.toSeconds(),
								POLL_INTERVAL.toSeconds()));
				}).retryWhen(Retry.max(3).filter(DataIntegrityViolationException.class::isInstance));
			});
		});
	}

	/** A client polls with its device code: pending, too fast, denied, expired, or its token, once. */
	Mono<DeviceToken> poll(String deviceCode) {
		return Mono.defer(() -> {
			if (deviceCode == null || deviceCode.isBlank()) {
				return Mono.error(new DeviceError("invalid_request"));
			}
			Instant now = Instant.now();
			return store.byDeviceCode(Secrets.hash(deviceCode))
				.switchIfEmpty(Mono.error(new DeviceError("expired_token")))
				.flatMap(authorization -> {
					if (authorization.tokenIssued()) {
						return Mono.error(new DeviceError("invalid_grant"));
					}
					if (authorization.denied()) {
						return Mono.error(new DeviceError("access_denied"));
					}
					if (!authorization.expiresAt().isAfter(now)) {
						return Mono.error(new DeviceError("expired_token"));
					}
					boolean tooFast = authorization.lastPollAt() != null
							&& authorization.lastPollAt().plus(POLL_INTERVAL).minusMillis(500).isAfter(now);
					return store.polled(authorization.id(), now).then(Mono.defer(() -> {
						if (tooFast) {
							return Mono.error(new DeviceError("slow_down"));
						}
						if (authorization.clientId() == null) {
							return Mono.error(new DeviceError("authorization_pending"));
						}
						return issue(authorization);
					}));
				});
		});
	}

	private Mono<DeviceToken> issue(ClientStore.StoredAuthorization authorization) {
		return store.issue(authorization.id()).flatMap(first -> {
			if (!first) {
				return Mono.error(new DeviceError("invalid_grant"));
			}
			String token = Secrets.clientToken();
			return store.replaceToken(authorization.clientId(), Secrets.hash(token), hint(token))
				.then(store.byToken(Secrets.hash(token)))
				.map(identity -> new DeviceToken(token, identity.name()));
		});
	}

	/**
	 * The pending authorization of a user code. Codes that match nothing count against the user, so that nobody can
	 * guess someone else's code (RFC 8628, section 5.1).
	 */
	private Mono<ClientStore.StoredAuthorization> waiting(Account account, String userCode) {
		return Mono.defer(() -> {
			String key = "code:user:" + account.id();
			throttle.check(key, MAX_WRONG_CODES, WRONG_CODES_WINDOW, Instant.now());
			return store.pendingByUserCode(normalCode(userCode), Instant.now())
				.switchIfEmpty(Mono.defer(() -> {
					throttle.record(key, WRONG_CODES_WINDOW, Instant.now());
					return Mono.error(Refusal.notFound("server.clients.noClientWaitsWith"));
				}));
		});
	}

	/** What the {@code /connect} page shows a signed-in user about a user code. */
	Mono<PendingAuthorization> pending(Account account, String userCode) {
		return waiting(account, userCode)
			.flatMap(authorization -> freeName(account, authorization.proposedName())
				.map(name -> new PendingAuthorization(authorization.userCode(), authorization.proposedName(), name,
						authorization.software(), authorization.expiresAt())));
	}

	/** The user approves: the client is created under the name they chose; the client gets its token at its next poll. */
	Mono<Void> approve(Account account, String userCode, String name) {
		return checkedName(name).then(waiting(account, userCode))
			.flatMap(authorization -> create(account.id(), account.username(), name.strip())
				.flatMap(created -> store.client(account.id(), name.strip()))
				.flatMap(client -> store.approve(authorization.id(), account.id(), client.id()))
				.doOnSuccess(done -> LOG.info("{} approved the client {} ({})", account.username(), name.strip(),
						authorization.software())));
	}

	Mono<Void> deny(Account account, String userCode) {
		return waiting(account, userCode)
			.flatMap(authorization -> store.deny(authorization.id())
				.doOnSuccess(done -> LOG.info("{} denied the client {}", account.username(), authorization.proposedName())));
	}

	Mono<Long> deleteExpired() {
		return store.deleteExpiredAuthorizations(Instant.now());
	}

	/** The proposed name, or with a suffix when the user already has a client of that name. */
	private Mono<String> freeName(Account account, String proposed) {
		return store.clients(account.id()).map(ClientStore.StoredClient::name).collectList().map(taken -> {
			if (!taken.contains(proposed)) {
				return proposed;
			}
			int suffix = 2;
			while (taken.contains(proposed + "-" + suffix)) {
				suffix++;
			}
			return proposed + "-" + suffix;
		});
	}

	private static String normalCode(String userCode) {
		if (userCode == null) {
			return "";
		}
		String letters = userCode.toUpperCase().replaceAll("[^A-Z]", "");
		return letters.length() == 8 ? letters.substring(0, 4) + "-" + letters.substring(4) : letters;
	}

	private static Mono<Void> checkedName(String name) {
		Text problem = name == null ? Text.of("server.clients.nameNeeded") : validName(name.strip());
		return problem == null ? Mono.empty() : Mono.error(Refusal.invalid("name", problem));
	}

	/** Why a client name is not valid, or {@code null}: 1 to 100 printable characters without {@code /}. */
	static Text validName(String name) {
		if (name.isEmpty() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
			return Text.of("server.clients.nameLength", "max", MAX_NAME);
		}
		if (name.contains("/")) {
			return Text.of("server.clients.noSlash");
		}
		return null;
	}

	private static String hint(String token) {
		return token.substring(token.length() - 4);
	}

	/**
	 * A client on the account page.
	 *
	 * @param name its name, unique per user
	 * @param fullName {@code username/client}
	 * @param tokenHint the last four characters of its token
	 * @param createdAt when it was created
	 * @param lastSeenAt when it last connected, or {@code null}
	 * @param engines the engines it reported last, or {@code null}
	 * @param machine what its machine is, in its user's words, shown in the rankings (F18 part 2), or {@code null}
	 */
	public record ClientView(String name, String fullName, String tokenHint, Instant createdAt, Instant lastSeenAt,
			JsonNode engines, String machine) {
	}

	/**
	 * A token shown once.
	 *
	 * @param name {@code username/client}
	 * @param token the token
	 */
	public record NewToken(String name, String token) {
	}

	/** The answer to a device authorization request (RFC 8628, section 3.2). */
	public record DeviceAuthorization(String deviceCode, String userCode, String verificationUri,
			String verificationUriComplete, long expiresIn, long interval) {
	}

	/**
	 * The token for an approved device code.
	 *
	 * @param token the client's token
	 * @param name {@code username/client}
	 */
	public record DeviceToken(String token, String name) {
	}

	/**
	 * A device authorization waiting for the user's approval.
	 *
	 * @param userCode the code the client shows
	 * @param proposedName the client's own name
	 * @param name the name it gets unless the user changes it
	 * @param software the client's software and version, or {@code null}
	 * @param expiresAt when it expires
	 */
	public record PendingAuthorization(String userCode, String proposedName, String name, String software,
			Instant expiresAt) {
	}

	/** A device token request's error, answered as {@code 400 {"error": ...}} (RFC 8628, section 3.5). */
	static final class DeviceError extends IllegalStateException {

		DeviceError(String error) {
			super(error);
		}
	}
}
