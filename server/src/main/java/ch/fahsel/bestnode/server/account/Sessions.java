package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpCookie;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.server.context.ServerSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Sessions in PostgreSQL (F05): the cookie holds 32 random bytes, the table only their SHA-256, so that a restart
 * signs nobody out. With "stay signed in" the cookie is persistent and the session lasts 30 days after its last use,
 * without it the cookie ends with the browser and the session after 12 hours. Last use is written at most once an
 * hour. In yolo mode every request is the yolo admin.
 */
@Component
class Sessions implements ServerSecurityContextRepository {

	static final Duration STAY_SIGNED_IN = Duration.ofDays(30);

	static final Duration BROWSER_SESSION = Duration.ofHours(12);

	static final Duration TOUCH_EVERY = Duration.ofHours(1);

	private static final String NAME = "BESTNODE_SESSION";

	private final AccountStore store;

	private final AccountProperties properties;

	private final SiteProperties site;

	Sessions(AccountStore store, AccountProperties properties, SiteProperties site) {
		this.store = store;
		this.properties = properties;
		this.site = site;
	}

	/** {@code __Host-BESTNODE_SESSION} under https, {@code BESTNODE_SESSION} otherwise. */
	String cookieName() {
		return site.secure() ? "__Host-" + NAME : NAME;
	}

	@Override
	public Mono<Void> save(ServerWebExchange exchange, SecurityContext context) {
		// Sessions are started by the sign-in, confirmation and reset endpoints, which set the cookie themselves.
		return Mono.empty();
	}

	@Override
	public Mono<SecurityContext> load(ServerWebExchange exchange) {
		if (properties.yolo()) {
			return Mono.just(new SecurityContextImpl(new AccountAuthentication(Account.YOLO, null)));
		}
		String token = token(exchange);
		if (token == null) {
			return Mono.empty();
		}
		return Mono.defer(() -> {
			Instant now = Instant.now();
			return store.session(Secrets.hash(token), now).flatMap(session -> {
				Account account = account(session.user());
				SecurityContext context = new SecurityContextImpl(
						new AccountAuthentication(account, session.id(), session.user().mustSetUp()));
				if (session.lastUsedAt().plus(TOUCH_EVERY).isAfter(now)) {
					return Mono.just(context);
				}
				// a persistent cookie is renewed with its session, so that it lasts 30 days after the last use
				return store.touchSession(session.id(), now, now.plus(lifetime(session.staySignedIn())))
					.then(Mono.fromRunnable(() -> {
						if (session.staySignedIn()) {
							exchange.getResponse().addCookie(cookie(token, true));
						}
					}))
					.thenReturn(context);
			});
		});
	}

	/** The session token of the request's cookie, or {@code null}. */
	String token(ServerWebExchange exchange) {
		HttpCookie cookie = exchange.getRequest().getCookies().getFirst(cookieName());
		return cookie == null || cookie.getValue().isEmpty() ? null : cookie.getValue();
	}

	/** Starts a session for a user and sets its cookie on the response. */
	Mono<UUID> start(ServerWebExchange exchange, UUID userId, boolean staySignedIn) {
		return Mono.defer(() -> {
			String token = Secrets.random();
			UUID id = UUID.randomUUID();
			Instant now = Instant.now();
			return store.createSession(id, userId, Secrets.hash(token), staySignedIn, now, now.plus(lifetime(staySignedIn)))
				.then(Mono.fromRunnable(() -> exchange.getResponse().addCookie(cookie(token, staySignedIn))))
				.thenReturn(id);
		});
	}

	/** Ends the request's session, if any, and clears its cookie. */
	Mono<Void> end(ServerWebExchange exchange) {
		String token = token(exchange);
		Mono<Void> delete = token == null ? Mono.empty() : store.deleteSession(Secrets.hash(token));
		return delete.then(Mono.fromRunnable(() -> clear(exchange)));
	}

	void clear(ServerWebExchange exchange) {
		exchange.getResponse().addCookie(base("").maxAge(0).build());
	}

	Account account(AccountStore.StoredUser user) {
		return new Account(user.id(), user.username(), user.email(),
				!user.mustSetUp() && (user.admin() || user.confirmed() && properties.admin(user.email())), user.language());
	}

	private ResponseCookie cookie(String token, boolean staySignedIn) {
		var builder = base(token);
		if (staySignedIn) {
			builder.maxAge(STAY_SIGNED_IN);
		}
		return builder.build();
	}

	private ResponseCookie.ResponseCookieBuilder base(String value) {
		return ResponseCookie.from(cookieName(), value).httpOnly(true).sameSite("Lax").secure(site.secure()).path("/");
	}

	private static Duration lifetime(boolean staySignedIn) {
		return staySignedIn ? STAY_SIGNED_IN : BROWSER_SESSION;
	}
}
