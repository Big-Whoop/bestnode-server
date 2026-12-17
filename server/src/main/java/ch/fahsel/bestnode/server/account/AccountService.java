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

	/** The site setting that lets users who are no admins create series (F34). */
	static final String USERS_CREATE_SERIES = "users-create-series";

	private static final Pattern USER_CODE = Pattern.compile("[A-Z]{4}-[A-Z]{4}");

	private final AccountStore store;

	private final Passwords passwords;

	private final Sessions sessions;

	private final Mailer mailer;

	private final Throttle throttle;

	private final ReactiveAuthenticationManager authentication;

	private final AccountProperties properties;

	private final SiteProperties site;

	private final AdminNotifications notifications;

	AccountService(AccountStore store, Passwords passwords, Sessions sessions, Mailer mailer, Throttle throttle,
			ReactiveAuthenticationManager authentication, AccountProperties properties, SiteProperties site,
			AdminNotifications notifications) {
		this.store = store;
		this.passwords = passwords;
		this.sessions = sessions;
		this.mailer = mailer;
		this.throttle = throttle;
		this.authentication = authentication;
		this.properties = properties;
		this.site = site;
		this.notifications = notifications;
	}

	// Registration

	Mono<Boolean> registrationOpen() {
		if (properties.yolo()) {
			return Mono.just(false);
		}
		return store.setting(REGISTRATION).map("open"::equals).defaultIfEmpty(false);
	}

	/** Whether users who are no admins may create series (F34); off unless an admin allowed it. */
	Mono<Boolean> usersMayCreateSeries() {
		return store.setting(USERS_CREATE_SERIES).map("on"::equals).defaultIfEmpty(false);
	}

	Mono<Void> setUsersMayCreateSeries(Account admin, boolean may) {
		LOG.info("{} {} users to create series", admin.username(), may ? "allowed" : "no longer allowed");
		return store.putSetting(USERS_CREATE_SERIES, may ? "on" : "off", admin.id(), Instant.now());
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
				.then(store.usernameTaken(username))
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
				.flatMap(userId -> store.confirm(userId, now)
					.flatMap(first -> store.userById(userId)
						.flatMap(user -> first && !user.disabled() ? notifications.registrationConfirmed(user, now).thenReturn(user)
								: Mono.just(user))))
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
				.onErrorMap(BlockedException.class, error -> new Refusal(403, "blocked",
						"this account is blocked; ask the site's admins"))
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
	 * Sets a new password with a reset link: every session ends and a new one starts. An unconfirmed account is
	 * confirmed by it, since the link reached its address.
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
					.flatMap(first -> first ? notifications.registrationConfirmed(user, now) : Mono.<Void>empty())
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

	// The initial admin (F13)

	/**
	 * Sets up the initial admin at its first sign-in: username, e-mail address and a new password, checked as at
	 * registration. The address counts as confirmed, since the operator typed it; if mail works, it gets one mail so
	 * that a typo shows. The admin's other sessions end.
	 */
	Mono<Account> setUp(Account account, UUID sessionId, String username, String email, String password) {
		return Mono.defer(() -> {
			String name = username == null ? "" : username.strip();
			String address = Usernames.normalEmail(email);
			var invalid = Usernames.invalidUsername(name)
				.filter(reason -> !name.equals(AccountStartup.INITIAL_ADMIN));
			if (invalid.isPresent()) {
				return Mono.error(Refusal.invalid("username", invalid.get()));
			}
			if (!Usernames.validEmail(address)) {
				return Mono.error(Refusal.invalid("email", "an e-mail address"));
			}
			return store.userById(account.id())
				.filter(AccountStore.StoredUser::mustSetUp)
				.switchIfEmpty(Mono.error(Refusal.conflict(null, "this account is set up already")))
				.flatMap(user -> passwords.check(password, name, address)
					.then(passwords.matches(password, user.passwordHash()))
					.flatMap(same -> same ? Mono.error(Refusal.invalid("password",
							"choose a password other than the initial one from the log")) : Mono.<Void>empty())
					.then(store.userByUsername(name).filter(other -> !other.id().equals(user.id())).hasElement()
						.zipWith(store.usernameTaken(name), (other, taken) -> other || taken && !name.equalsIgnoreCase(user.username())))
					.flatMap(taken -> taken ? Mono.error(Refusal.conflict("username", "this username is taken"))
							: Mono.<Void>empty())
					.then(store.userByEmail(address).filter(other -> !other.id().equals(user.id())).hasElement())
					.flatMap(taken -> taken ? Mono.error(Refusal.conflict("email", "this e-mail address has an account"))
							: Mono.<Void>empty())
					.then(passwords.hash(password))
					.flatMap(hash -> store.completeSetup(user.id(), name, address, hash, Instant.now()))
					.onErrorMap(DataIntegrityViolationException.class,
							error -> Refusal.conflict("username", "this username or e-mail address is taken"))
					.flatMap(done -> done ? Mono.<Void>empty()
							: Mono.error(Refusal.conflict(null, "this account is set up already")))
					.then(store.deleteSessions(user.id(), sessionId))
					.then(store.userById(user.id()))
					.doOnNext(done -> LOG.info("The initial admin is set up as {}", done.username()))
					.flatMap(done -> mailer.send(done.email(), "your admin account is set up", """
							Your admin account %s on %s is set up with this e-mail address.
							Sign in here:
							%s""".formatted(done.username(), site.siteName(), site.link("/sign-in")))
						.onErrorResume(Refusal.class, error -> {
							LOG.warn("The mail about the admin's setup could not be sent: {}", error.getMessage());
							return Mono.empty();
						})
						.thenReturn(sessions.account(done))));
		});
	}

	/** Registration and sign-in exist only with accounts, not in yolo mode. */
	private Mono<Void> accountsOn() {
		return properties.yolo() ? Mono.error(Refusal.notFound("there are no accounts in yolo mode")) : Mono.empty();
	}
}
