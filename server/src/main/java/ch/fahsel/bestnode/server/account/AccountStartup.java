package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.ApplicationExit;
import ch.fahsel.bestnode.server.game.SiteProperties;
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
 * At start-up (F05): refuses yolo mode on a database that has users, creates the initial admin on an empty database
 * and writes its password to the log (F13), and then once a day deletes unconfirmed accounts older than 7 days, expired
 * sessions and expired device authorizations.
 */
@Component
class AccountStartup implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(AccountStartup.class);

	static final Duration CLEAN_UP_EVERY = Duration.ofDays(1);

	/** The initial admin's username until its setup. */
	static final String INITIAL_ADMIN = "admin";

	private final AccountStore store;

	private final Passwords passwords;

	private final ClientAccounts clients;

	private final AccountProperties properties;

	private final ApplicationExit exit;

	private final SiteProperties site;

	private Disposable running;

	AccountStartup(AccountStore store, Passwords passwords, ClientAccounts clients, AccountProperties properties,
			ApplicationExit exit, SiteProperties site) {
		this.store = store;
		this.passwords = passwords;
		this.clients = clients;
		this.properties = properties;
		this.exit = exit;
		this.site = site;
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
		// a fresh server without its admin is of no use, and the operator should see why
		return initialAdmin().onErrorResume(error -> {
			LOG.error("The initial admin could not be created: {}", error.getMessage(), error);
			exit.exit(1);
			return Mono.empty();
		}).thenMany(Flux.interval(Duration.ZERO, CLEAN_UP_EVERY).concatMap(tick -> cleanUp()));
	}

	/**
	 * The initial admin (F13): on a database without users it is created; while it is not set up, every start gives it
	 * a new password. The password goes only to the log.
	 */
	private Mono<Void> initialAdmin() {
		return store.countUsers().flatMap(users -> {
			if (users == 0) {
				String password = Secrets.initialPassword();
				UUID id = UUID.randomUUID();
				return passwords.hash(password)
					.flatMap(hash -> store.createInitialAdmin(id, INITIAL_ADMIN, hash, Instant.now()))
					.then(Mono.fromRunnable(() -> logPassword(INITIAL_ADMIN, password)));
			}
			return store.userToSetUp().flatMap(admin -> {
				String password = Secrets.initialPassword();
				return passwords.hash(password)
					.flatMap(hash -> store.setPassword(admin.id(), hash))
					.then(store.deleteSessions(admin.id(), null))
					.then(Mono.fromRunnable(() -> logPassword(admin.username(), password)));
			});
		});
	}

	private void logPassword(String username, String password) {
		LOG.warn("""

				================================================================
				BestNode initial admin: sign in at {}
				  username: {}
				  password: {}
				Choose a new password and give an e-mail address at the first sign-in.
				Until then every start gives this account a new password.
				================================================================""", site.link("/sign-in"), username, password);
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
