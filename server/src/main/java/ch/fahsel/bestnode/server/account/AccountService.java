package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.game.SiteProperties;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Registration with e-mail confirmation, sign-in, password reset and change, and the registration switch (F05).
 * Answers never tell whether an e-mail address has an account.
 */
@Service
class AccountService {

	private static final Logger LOG = LoggerFactory.getLogger(AccountService.class);

	static final Duration CONFIRMATION_VALID = Duration.ofHours(24);

	static final Duration RESET_VALID = Duration.ofHours(1);

	static final Duration UNCONFIRMED_KEPT = Duration.ofDays(7);

	static final int MAX_FAILED_SIGN_INS = 10;

	static final Duration SIGN_IN_WINDOW = Duration.ofMinutes(15);

	static final int MAX_MAILS = 5;

	static final Duration MAIL_WINDOW = Duration.ofHours(1);

	static final String REGISTRATION = "registration";

	private static final Pattern USER_CODE = Pattern.compile("[A-Z]{4}-[A-Z]{4}");

	private final AccountStore store;

	private final Passwords passwords;

	private final Sessions sessions;

	private final Mailer mailer;

	private final Throttle throttle;

	private final ReactiveAuthenticationManager authentication;

	private final AccountProperties properties;

	private final SiteProperties site;

	AccountService(AccountStore store, Passwords passwords, Sessions sessions, Mailer mailer, Throttle throttle,
			ReactiveAuthenticationManager authentication, AccountProperties properties, SiteProperties site) {
		this.store = store;
		this.passwords = passwords;
		this.sessions = sessions;
		this.mailer = mailer;
		this.throttle = throttle;
		this.authentication = authentication;
		this.properties = properties;
		this.site = site;
	}

	// Registration

	Mono<Boolean> registrationOpen() {
		if (properties.yolo()) {
			return Mono.just(false);
		}
		return store.setting(REGISTRATION).map("open"::equals).defaultIfEmpty(false);
	}

	Mono<Void> setRegistrationOpen(Account admin, boolean open) {
		LOG.info("{} {} the registration", admin.username(), open ? "opened" : "closed");
		return store.putSetting(REGISTRATION, open ? "open" : "closed", admin.id(), Instant.now());
	}

	/**
	 * Registers an unconfirmed account and mails its confirmation link; a known address gets a mail that it has an
	 * account instead, with the same answer. {@code connect} is a device authorization's user code, which the
	 * confirmation link carries back to {@code /connect}.
	 */
	Mono<Void> register(String username, String email, String password, String connect, String ip) {
		return accountsOn().then(registrationOpen()).flatMap(open -> {
			if (!open) {
				return Mono.error(Refusal.forbidden("registration is closed"));
			}
			String address = Usernames.normalEmail(email);
			var invalid = Usernames.invalidUsername(username);
			if (invalid.isPresent()) {
				return Mono.error(Refusal.invalid("username", invalid.get()));
			}
			if (!Usernames.validEmail(address)) {
				return Mono.error(Refusal.invalid("email", "an e-mail address"));
			}
			String code = connect == null || !USER_CODE.matcher(connect).matches() ? null : connect;
			Instant now = Instant.now();
			throttle.attempt("mail:ip:" + ip, MAX_MAILS, MAIL_WINDOW, now);
			throttle.attempt("mail:email:" + address, MAX_MAILS, MAIL_WINDOW, now);
			return passwords.check(password, username, address)
				.then(store.userByUsername(username).hasElement())
				.flatMap(taken -> taken ? Mono.error(Refusal.conflict("username", "this username is taken"))
						: store.userByEmail(address)
							// the same hash as for a new account, so that the time does not tell the address is known
							.flatMap(known -> passwords.hash(password).then(mailer.send(address, "you already have an account", """
									Someone, probably you, tried to register with this e-mail address, which already has an account \
									(username %s).

									If you forgot your password, set a new one here:
									%s

									If it was not you, you can ignore this mail.""".formatted(known.username(),
									site.link("/password-forgotten")))).thenReturn(true))
							.switchIfEmpty(Mono.defer(() -> create(username, address, password, code, now)).thenReturn(true)))
				.then();
		});
	}

	private Mono<Void> create(String username, String email, String password, String connect, Instant now) {
		UUID id = UUID.randomUUID();
		return passwords.hash(password)
			.flatMap(hash -> store.createUser(new AccountStore.StoredUser(id, username, email, hash, null, false, now)))
			.onErrorMap(DataIntegrityViolationException.class,
					error -> Refusal.conflict("username", "this username is taken"))
			.doOnSuccess(done -> LOG.info("Account {} registered, not confirmed yet", username))
			.then(sendConfirmation(id, email, connect, now));
	}

	private Mono<Void> sendConfirmation(UUID userId, String email, String connect, Instant now) {
		String token = Secrets.random();
		String link = site.link("/confirm#token=" + token + (connect == null ? "" : "&connect=" + connect));
		return store.createToken(userId, "confirm", Secrets.hash(token), now.plus(CONFIRMATION_VALID))
			.then(mailer.send(email, "confirm your e-mail address", """
					Confirm your e-mail address to finish your registration:
					%s

					The link works once, within 24 hours. If you did not register, you can ignore this mail.""".formatted(link)));
	}

	/** Uses up a confirmation link: the account is confirmed and signed in. */
	Mono<Account> confirm(String token, ServerWebExchange exchange) {
		return accountsOn().then(Mono.defer(() -> {
			if (token == null || token.isBlank()) {
				return Mono.error(Refusal.invalid("token", "the link's token is missing"));
			}
			Instant now = Instant.now();
			return store.useToken("confirm", Secrets.hash(token), now)
				.switchIfEmpty(Mono.error(Refusal.invalid("token", "this link is used up or has expired")))
				.flatMap(userId -> store.confirm(userId, now).then(store.userById(userId)))
				.filter(user -> !user.disabled())
				.switchIfEmpty(Mono.error(Refusal.invalid("token", "this account is disabled")))
				.flatMap(user -> {
					LOG.info("Account {} confirmed its e-mail address", user.username());
					return sessions.start(exchange, user.id(), true).thenReturn(sessions.account(user));
				});
		}));
	}

	/** Sends a new confirmation link to an unconfirmed account; the older one stops working. */
	Mono<Void> resend(String email, String ip) {
		return accountsOn().then(Mono.defer(() -> {
			String address = Usernames.normalEmail(email);
			Instant now = Instant.now();
			throttle.attempt("mail:ip:" + ip, MAX_MAILS, MAIL_WINDOW, now);
			if (!Usernames.validEmail(address)) {
				return Mono.error(Refusal.invalid("email", "an e-mail address"));
			}
			throttle.attempt("mail:email:" + address, MAX_MAILS, MAIL_WINDOW, now);
			return store.userByEmail(address)
				.filter(user -> !user.confirmed() && !user.disabled())
				.flatMap(user -> sendConfirmation(user.id(), user.email(), null, now));
		}));
	}

	// Sign-in

	/** Signs in with username or e-mail address; the same 401 for every failure except "not confirmed". */
	Mono<Account> signIn(String login, String password, boolean staySignedIn, String ip, ServerWebExchange exchange) {
		return accountsOn().then(Mono.defer(() -> {
			if (login == null || login.isBlank() || password == null) {
				return Mono.error(Refusal.unauthorized("wrong login or password"));
			}
			Instant now = Instant.now();
			String loginKey = "signin:login:" + login.strip().toLowerCase();
			String ipKey = "signin:ip:" + ip;
			throttle.check(loginKey, MAX_FAILED_SIGN_INS, SIGN_IN_WINDOW, now);
			throttle.check(ipKey, MAX_FAILED_SIGN_INS, SIGN_IN_WINDOW, now);
			return authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(login.strip(), password))
				.map(result -> ((AccountDetails) result.getPrincipal()).user())
				.onErrorMap(NotConfirmedException.class, error -> new Refusal(403, "confirmation",
						"your e-mail address is not confirmed yet; use the link in the mail, or ask for a new one"))
				.onErrorMap(AuthenticationException.class, error -> {
					throttle.record(loginKey, SIGN_IN_WINDOW, now);
					throttle.record(ipKey, SIGN_IN_WINDOW, now);
					return Refusal.unauthorized("wrong login or password");
				})
				.flatMap(user -> sessions.start(exchange, user.id(), staySignedIn).thenReturn(sessions.account(user)));
		}));
	}

	/** Ends every session of the user, the current one too. */
	Mono<Void> signOutEverywhere(Account account, ServerWebExchange exchange) {
		return store.deleteSessions(account.id(), null).then(Mono.fromRunnable(() -> sessions.clear(exchange)));
	}

	// Passwords

	/**
	 * Mails a reset link to an account that is not disabled; always the same answer. An unconfirmed account gets one
	 * too: the reset confirms it, so that whoever owns the address can take back an account someone else registered
	 * with it.
	 */
	Mono<Void> requestReset(String email, String ip) {
		return accountsOn().then(Mono.defer(() -> {
			String address = Usernames.normalEmail(email);
			Instant now = Instant.now();
			throttle.attempt("mail:ip:" + ip, MAX_MAILS, MAIL_WINDOW, now);
			if (!Usernames.validEmail(address)) {
				return Mono.error(Refusal.invalid("email", "an e-mail address"));
			}
			throttle.attempt("mail:email:" + address, MAX_MAILS, MAIL_WINDOW, now);
			return store.userByEmail(address)
				.filter(user -> !user.disabled())
				.flatMap(user -> sendReset(user, now));
		}));
	}

	Mono<Void> sendReset(AccountStore.StoredUser user, Instant now) {
		String token = Secrets.random();
		return store.createToken(user.id(), "reset", Secrets.hash(token), now.plus(RESET_VALID))
			.then(mailer.send(user.email(), "set your password", """
					Set a new password for your account %s here:
					%s

					The link works once, within an hour. If you did not ask for it, you can ignore this mail."""
				.formatted(user.username(), site.link("/reset#token=" + token))));
	}

	/**
	 * Sets a new password with a reset link: every session ends and a new one starts. A bootstrap account is confirmed
	 * by it, since the link reached its address.
	 */
	Mono<Account> reset(String token, String password, ServerWebExchange exchange) {
		return accountsOn().then(Mono.defer(() -> {
			if (token == null || token.isBlank()) {
				return Mono.error(Refusal.invalid("token", "the link's token is missing"));
			}
			Instant now = Instant.now();
			String hash = Secrets.hash(token);
			return store.peekToken("reset", hash, now)
				.switchIfEmpty(Mono.error(Refusal.invalid("token", "this link is used up or has expired")))
				.flatMap(store::userById)
				.flatMap(user -> passwords.check(password, user.username(), user.email())
					.then(passwords.hash(password))
					.flatMap(newHash -> store.useToken("reset", hash, now)
						.switchIfEmpty(Mono.error(Refusal.invalid("token", "this link is used up or has expired")))
						.then(store.setPassword(user.id(), newHash)))
					.then(store.confirm(user.id(), now))
					.then(store.deleteSessions(user.id(), null))
					.then(sessions.start(exchange, user.id(), true))
					.then(store.userById(user.id()))
					.map(sessions::account)
					.doOnSuccess(account -> LOG.info("Account {} set a new password with a reset link", user.username())));
		}));
	}

	/** Changes the password; the user's other sessions end. */
	Mono<Void> changePassword(Account account, UUID sessionId, String current, String password) {
		String key = "password:user:" + account.id();
		return Mono.fromRunnable(() -> throttle.check(key, MAX_FAILED_SIGN_INS, SIGN_IN_WINDOW, Instant.now()))
			.then(store.userById(account.id()))
			.flatMap(user -> passwords.matches(current == null ? "" : current, user.passwordHash())
				.flatMap(right -> right ? passwords.check(password, user.username(), user.email())
					.then(passwords.hash(password))
					.flatMap(hash -> store.setPassword(user.id(), hash))
					.then(store.deleteSessions(user.id(), sessionId))
					.doOnSuccess(done -> LOG.info("Account {} changed its password", user.username()))
						: Mono.fromRunnable(() -> throttle.record(key, SIGN_IN_WINDOW, Instant.now()))
							.then(Mono.<Void>error(Refusal.invalid("current", "the current password is wrong")))));
	}

	/** Registration and sign-in exist only with accounts, not in yolo mode. */
	private Mono<Void> accountsOn() {
		return properties.yolo() ? Mono.error(Refusal.notFound("there are no accounts in yolo mode")) : Mono.empty();
	}
}
