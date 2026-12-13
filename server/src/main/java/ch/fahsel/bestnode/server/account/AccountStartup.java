package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.ApplicationExit;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * At start-up (F05): refuses yolo mode on a database that has users, creates the bootstrap account if it is missing
 * and mails it a password-reset link, and then once a day deletes unconfirmed accounts older than 7 days, expired
 * sessions and expired device authorizations.
 */
@Component
class AccountStartup implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(AccountStartup.class);

	static final Duration CLEAN_UP_EVERY = Duration.ofDays(1);

	private final AccountStore store;

	private final AccountService accounts;

	private final ClientAccounts clients;

	private final AccountProperties properties;

	private final ApplicationExit exit;

	private Disposable running;

	AccountStartup(AccountStore store, AccountService accounts, ClientAccounts clients, AccountProperties properties,
			ApplicationExit exit) {
		this.store = store;
		this.accounts = accounts;
		this.clients = clients;
		this.properties = properties;
		this.exit = exit;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = work().subscribe(nothing -> {
			}, error -> LOG.error("The accounts' start-up and clean-up stopped: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	/** Before the tournaments, so that yolo mode on a database with users stops the server first. */
	@Override
	public int getPhase() {
		return DEFAULT_PHASE - 1024;
	}

	Flux<Long> work() {
		if (properties.yolo()) {
			return store.countUsers().flatMapMany(users -> {
				if (users > 0) {
					LOG.error("bestnode.account.yolo is set, but the database has {} users: a server with users does "
							+ "not start in yolo mode, where everyone is an admin. Remove bestnode.account.yolo.", users);
					exit.exit(1);
				}
				else {
					LOG.warn("YOLO MODE: bestnode.account.yolo is set, so everyone who reaches this site and every client "
							+ "that connects acts as an admin. Use it only for local runs, tests and trusted networks.");
				}
				return Flux.empty();
			});
		}
		return bootstrap().thenMany(Flux.interval(Duration.ZERO, CLEAN_UP_EVERY).concatMap(tick -> cleanUp()));
	}

	private Mono<Void> bootstrap() {
		AccountProperties.Bootstrap bootstrap = properties.bootstrap();
		if (bootstrap == null) {
			return Mono.empty();
		}
		String email = Usernames.normalEmail(bootstrap.email());
		String username = bootstrap.username().strip();
		if (Usernames.invalidUsername(username).filter(reason -> !reason.equals("this name is reserved")).isPresent()
				|| !Usernames.validEmail(email)) {
			LOG.error("bestnode.account.bootstrap is not valid: username {} and e-mail {}", username, email);
			return Mono.empty();
		}
		return store.userByEmail(email)
			.hasElement()
			.zipWith(store.userByUsername(username).hasElement(), (byEmail, byName) -> byEmail || byName)
			.flatMap(exists -> {
				if (exists) {
					return Mono.empty();
				}
				Instant now = Instant.now();
				var user = new AccountStore.StoredUser(UUID.randomUUID(), username, email, null, null, false, now);
				LOG.info("Bootstrap account {} created; a mail with a link to set its password goes to {}", username, email);
				return store.createUser(user)
					.then(accounts.sendReset(user, now))
					.onErrorResume(Refusal.class, error -> {
						LOG.warn("The bootstrap account's mail could not be sent ({}); ask for a password reset", error.getMessage());
						return Mono.empty();
					});
			});
	}

	private Mono<Long> cleanUp() {
		Instant now = Instant.now();
		return store.deleteUnconfirmed(now.minus(AccountService.UNCONFIRMED_KEPT))
			.doOnNext(deleted -> {
				if (deleted > 0) {
					LOG.info("Deleted {} accounts that were not confirmed within 7 days", deleted);
				}
			})
			.then(store.deleteExpiredSessions(now))
			.then(clients.deleteExpired())
			.onErrorResume(error -> {
				LOG.warn("The daily clean-up of accounts failed: {}", error.getMessage());
				return Mono.just(0L);
			});
	}
}
