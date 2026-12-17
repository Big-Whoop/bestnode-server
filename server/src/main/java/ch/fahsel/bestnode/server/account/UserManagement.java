package ch.fahsel.bestnode.server.account;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Closing one's own account and the admins' user management (F42, ADR 0057): list, look at, edit, block, unblock and
 * delete users. A closed account stays as a tombstone with its username; one without history goes entirely.
 */
@Service
class UserManagement {

	private static final Logger LOG = LoggerFactory.getLogger(UserManagement.class);

	/** The longest note an admin gives with a block. */
	static final int MAX_NOTE = 500;

	private final AccountStore store;

	private final ClientStore clients;

	private final ClientRevocations revocations;

	private final UserTournaments tournaments;

	private final UserBooks books;

	private final Passwords passwords;

	private final Sessions sessions;

	private final Mailer mailer;

	private final Throttle throttle;

	private final AccountService accounts;

	private final AccountProperties properties;

	private final TransactionalOperator transaction;

	UserManagement(AccountStore store, ClientStore clients, ClientRevocations revocations, UserTournaments tournaments,
			UserBooks books, Passwords passwords, Sessions sessions, Mailer mailer, Throttle throttle,
			AccountService accounts, AccountProperties properties, ReactiveTransactionManager transactions) {
		this.store = store;
		this.clients = clients;
		this.revocations = revocations;
		this.tournaments = tournaments;
		this.books = books;
		this.passwords = passwords;
		this.sessions = sessions;
		this.mailer = mailer;
		this.throttle = throttle;
		this.accounts = accounts;
		this.properties = properties;
		this.transaction = TransactionalOperator.create(transactions);
	}

	// Closing one's own account

	/** What closing the account would do, for the confirmation. */
	Mono<Closure> closure(UUID userId) {
		return open(userId).flatMap(user -> Mono.zip(tournaments.footprint(user.id(), user.username()), books.books(user.id()),
				clients.clients(user.id()).count())
			.map(all -> new Closure(all.getT1(), all.getT2(), all.getT3().intValue())));
	}

	/** The user closes their own account with their password; the session ends. */
	Mono<Void> close(Account account, String password, ServerWebExchange exchange) {
		String key = "close:user:" + account.id();
		return Mono.fromRunnable(() -> throttle.check(key, AccountService.MAX_FAILED_SIGN_INS,
				AccountService.SIGN_IN_WINDOW, Instant.now()))
			.then(open(account.id()))
			.flatMap(user -> passwords.matches(password == null ? "" : password, user.passwordHash())
				.flatMap(right -> right ? Mono.just(user)
						: Mono.fromRunnable(() -> throttle.record(key, AccountService.SIGN_IN_WINDOW, Instant.now()))
							.then(Mono.<AccountStore.StoredUser>error(Refusal.unauthorized("the password is wrong")))))
			.flatMap(user -> closeAccount(user, null, "your account is closed", """
					Your account %s is closed, as you asked. Its e-mail address, password and clients are deleted; \
					the games it played stay under its username, which nobody else can take.

					If it was not you, write to the site's admins.""".formatted(user.username())))
			.then(Mono.fromRunnable(() -> sessions.clear(exchange)));
	}

	// The users page

	/** A page of users and how many there are. */
	Mono<UserPage> list(String query, String state, Boolean adminsOnly, String sort, boolean descending, int page) {
		UserState filter = null;
		if (state != null && !state.isBlank()) {
			filter = UserState.of(state).orElse(null);
			if (filter == null) {
				return Mono.error(Refusal.invalid("state", "active, unconfirmed, setting-up, blocked or closed"));
			}
		}
		var request = new UserQuery(query == null ? "" : query.strip().toLowerCase(java.util.Locale.ROOT), filter,
				Boolean.TRUE.equals(adminsOnly), UserQuery.Sort.of(sort), descending, Math.max(0, page));
		return Mono.zip(store.users(request, properties.admins()).collectList(),
				store.countUsers(request, properties.admins()), tournaments.connectedClients())
			.map(all -> new UserPage(all.getT1().stream().map(row -> summary(row, all.getT3())).toList(), all.getT2(),
					request.page(), UserQuery.PAGE));
	}

	/** One user with their clients, tournaments, series and what closing them would do. */
	Mono<UserDetail> detail(UUID id) {
		return store.userRow(id, properties.admins())
			.switchIfEmpty(Mono.error(Refusal.notFound("no such user")))
			.flatMap(row -> Mono.zip(clients.clients(id).collectList(), tournaments.connectedClients(),
					store.tournamentsOf(id, row.username()).collectList(), store.seriesOf(id).collectList(),
					row.closedAt() == null ? tournaments.footprint(id, row.username())
							: Mono.just(UserTournaments.UserFootprint.NONE),
					row.closedAt() == null ? books.books(id) : Mono.just(new UserBooks.BookCounts(0, 0)))
				.map(all -> new UserDetail(summary(row, all.getT2()), row.blockedBy(), row.blockedAt(), row.blockNote(),
						row.closedBy(), all.getT1().stream()
							.map(client -> new ClientSummary(client.name(), client.machine(), client.lastSeenAt(),
									all.getT2().contains(row.username() + "/" + client.name())))
							.toList(),
						all.getT3(), all.getT4(), new Closure(all.getT5(), all.getT6(), all.getT1().size()))));
	}

	/** An admin changes a user's username, e-mail address, admin flag or confirms the account. */
	Mono<UserDetail> edit(Account admin, UUID id, UserEdit edit) {
		return open(id).flatMap(user -> {
			Mono<Void> changes = Mono.empty();
			if (edit.username() != null && !edit.username().strip().equals(user.username())) {
				changes = changes.then(rename(admin, user, edit.username().strip()));
			}
			if (edit.email() != null && !Usernames.normalEmail(edit.email()).equals(user.email())) {
				changes = changes.then(changeEmail(admin, user, Usernames.normalEmail(edit.email())));
			}
			if (edit.admin() != null) {
				changes = changes.then(setAdmin(admin, user, edit.admin()));
			}
			if (Boolean.TRUE.equals(edit.confirmed()) && !user.confirmed()) {
				changes = changes.then(store.confirm(id, Instant.now())).then()
					.doOnSuccess(done -> LOG.info("{} confirmed the account {} by hand", admin.username(), user.username()));
			}
			return changes;
		}).then(Mono.defer(() -> detail(id)));
	}

	/** Sends a user the mail to set a new password; an admin never sees or sets one. */
	Mono<Void> sendReset(Account admin, UUID id) {
		return open(id).flatMap(user -> {
			if (user.email() == null) {
				return Mono.error(Refusal.conflict(null, "this account has no e-mail address"));
			}
			LOG.info("{} sent {} a password reset link", admin.username(), user.username());
			return accounts.sendReset(user, Instant.now());
		});
	}

	/** Signs a user out everywhere. */
	Mono<Void> signOut(Account admin, UUID id) {
		return open(id).flatMap(user -> store.deleteSessions(user.id(), null)
			.doOnSuccess(done -> LOG.info("{} signed {} out everywhere", admin.username(), user.username())));
	}

	/** Blocks a user: their sessions end, their clients are closed, they leave the tournaments; reversible. */
	Mono<UserDetail> block(Account admin, UUID id, String note) {
		String text = note == null || note.isBlank() ? null : note.strip();
		if (text != null && text.length() > MAX_NOTE) {
			return Mono.error(Refusal.invalid("note", "at most " + MAX_NOTE + " characters"));
		}
		return open(id).flatMap(user -> {
			if (user.disabled()) {
				return Mono.error(Refusal.conflict(null, user.username() + " is blocked already"));
			}
			Instant now = Instant.now();
			return notMe(admin, user, "block")
				.then(guarded(user, store.block(user.id(), admin.id(), text, now)))
				.then(store.deleteSessions(user.id(), null))
				.then(revokeClients(user))
				.then(tournaments.leave(user.id(), user.username(), false, now))
				.flatMap(left -> mail(user, "your account is blocked", """
						An admin blocked your account %s. You cannot sign in, and your clients cannot connect, until an \
						admin unblocks it.%s""".formatted(user.username(), text == null ? "" : "\n\nThe admin's note:\n" + text))
					.doOnSuccess(done -> LOG.info("{} blocked {}: {} running entries withdrawn, {} entries before the "
							+ "start removed", admin.username(), user.username(), left.entriesRunning(),
							left.entriesBeforeStart())));
		}).then(Mono.defer(() -> detail(id)));
	}

	/** Unblocks a user: they may sign in and their clients connect again; their entries do not come back. */
	Mono<UserDetail> unblock(Account admin, UUID id) {
		return open(id).flatMap(user -> {
			if (!user.disabled()) {
				return Mono.error(Refusal.conflict(null, user.username() + " is not blocked"));
			}
			return store.unblock(user.id())
				.then(tournaments.unblocked(user.id()))
				.then(mail(user, "your account is open again", """
						An admin unblocked your account %s. You can sign in again, and your clients connect again."""
					.formatted(user.username())))
				.doOnSuccess(done -> LOG.info("{} unblocked {}", admin.username(), user.username()));
		}).then(Mono.defer(() -> detail(id)));
	}

	/** An admin deletes a user: as closing it, with a mail that an admin did it. */
	Mono<Void> delete(Account admin, UUID id) {
		return open(id).flatMap(user -> notMe(admin, user, "delete")
			.then(closeAccount(user, admin, "your account was deleted", """
					An admin deleted your account %s. Its e-mail address, password and clients are deleted; the games \
					it played stay under its username.""".formatted(user.username()))));
	}

	// Closing

	/**
	 * Closes an account (ADR 0057): disabled at once, its clients closed, out of the tournaments, its books deleted or
	 * kept, a last mail, then a tombstone, or removed entirely without history.
	 */
	private Mono<Void> closeAccount(AccountStore.StoredUser user, Account admin, String subject, String text) {
		if (user.mustSetUp()) {
			return Mono.error(Refusal.conflict(null, "the initial admin is set up first"));
		}
		Instant now = Instant.now();
		return store.hasHistory(user.id(), user.username())
			.flatMap(played -> {
				return guarded(user, store.disable(user.id()))
					.then(revokeClients(user))
					.then(tournaments.leave(user.id(), user.username(), true, now))
					.flatMap(left -> books.release(user.id())
						.flatMap(released -> {
							// a book kept for others makes history; one used only by the user's own deleted tournaments does not
							boolean history = played || released.kept() > 0;
							return mail(user, subject, text)
							.then((history ? store.tombstone(user.id(), admin == null ? null : admin.id(), now)
									: store.deleteUser(user.id())).as(transaction::transactional))
							.doOnSuccess(done -> LOG.info("{} {} {}{}: {} running entries withdrawn, {} tournaments "
									+ "deleted, {} go on without owner, {} books deleted, {} kept",
									admin == null ? user.username() : admin.username(),
									admin == null ? "closed the account" : "deleted the account", user.username(),
									history ? "" : " without history, removed entirely", left.entriesRunning(),
									left.ownedUnstarted(), left.ownedRunning(), released.deleted(), released.kept()));
						}));
			});
	}

	private Mono<Void> rename(Account admin, AccountStore.StoredUser user, String name) {
		var invalid = Usernames.invalidUsername(name);
		if (invalid.isPresent()) {
			return Mono.error(Refusal.invalid("username", invalid.get()));
		}
		return tournaments.involved(user.username())
			.flatMap(involved -> involved ? Mono.<Void>error(Refusal.conflict("username", user.username()
					+ " plays in or is entered in a tournament that is not finished; rename after it"))
					: Mono.<Void>empty())
			.then(store.usernameTaken(name))
			.flatMap(taken -> taken && !name.equalsIgnoreCase(user.username())
					? Mono.<Void>error(Refusal.conflict("username", "this username is taken")) : Mono.<Void>empty())
			.then(clients.clients(user.id()).collectList())
			.flatMap(owned -> store.rename(user.id(), user.username(), name, Instant.now())
				.as(transaction::transactional)
				.onErrorMap(DataIntegrityViolationException.class,
						error -> Refusal.conflict("username", "this username is taken"))
				.then(tournaments.renamed(user.id(), name))
				.then(Mono.fromRunnable(() -> owned
					.forEach(client -> revocations.renamed(user.username() + "/" + client.name())))))
			.then()
			.doOnSuccess(done -> LOG.info("{} renamed the user {} to {}", admin.username(), user.username(), name));
	}

	private Mono<Void> changeEmail(Account admin, AccountStore.StoredUser user, String email) {
		if (!Usernames.validEmail(email)) {
			return Mono.error(Refusal.invalid("email", "an e-mail address"));
		}
		return store.userByEmail(email)
			.hasElement()
			.flatMap(taken -> taken ? Mono.<Void>error(Refusal.conflict("email", "this e-mail address has an account"))
					: Mono.<Void>empty())
			.then(Mono.defer(() -> {
				boolean wasAdmin = sessions.account(user).admin();
				var changed = new AccountStore.StoredUser(user.id(), user.username(), email, user.passwordHash(),
						user.confirmedAt(), user.disabled(), user.createdAt(), user.admin(), user.mustSetUp());
				// mail tokens sent to the old address no longer work
				Mono<Void> write = store.setEmail(user.id(), email).then(store.deleteMailTokens(user.id()));
				return wasAdmin && !sessions.account(changed).admin() ? guarded(user, write)
						: write.as(transaction::transactional);
			}))
			.onErrorMap(DataIntegrityViolationException.class,
					error -> Refusal.conflict("email", "this e-mail address has an account"))
			.then(user.email() == null ? Mono.<Void>empty() : mail(user, "your e-mail address was changed", """
					An admin changed the e-mail address of your account %s to %s. Mails go there from now on.

					If this is wrong, write to the site's admins.""".formatted(user.username(), email)))
			.doOnSuccess(done -> LOG.info("{} changed the e-mail address of {}", admin.username(), user.username()));
	}

	private Mono<Void> setAdmin(Account admin, AccountStore.StoredUser user, boolean flag) {
		if (!flag && user.confirmed() && properties.admin(user.email())) {
			return Mono.error(Refusal.conflict("admin", user.username()
					+ " is an admin from the configuration (bestnode.account.admins)"));
		}
		if (flag == user.admin()) {
			return Mono.empty();
		}
		Mono<Void> change = flag ? store.setAdmin(user.id(), true)
				: notMe(admin, user, "demote").then(guarded(user, store.setAdmin(user.id(), false)));
		return change
			.doOnSuccess(done -> LOG.info("{} {} {}", admin.username(), flag ? "made an admin of" : "took the admin flag of",
					user.username()));
	}

	// Guards

	/** An account that is not closed; a closed one is read-only. */
	private Mono<AccountStore.StoredUser> open(UUID id) {
		return store.userRow(id, properties.admins())
			.switchIfEmpty(Mono.error(Refusal.notFound("no such user")))
			.flatMap(row -> row.closedAt() != null ? Mono.error(Refusal.conflict(null, "the account is closed"))
					: store.userById(id));
	}

	/**
	 * Runs a change that can take an admin away under the admins' lock, after {@link #keepsAnAdmin}, in one
	 * transaction: two such changes at the same time cannot both pass the guard.
	 */
	private Mono<Void> guarded(AccountStore.StoredUser user, Mono<Void> change) {
		return store.lockAdmins().then(keepsAnAdmin(user)).then(change).as(transaction::transactional);
	}

	/** Refuses to leave BestNode without an admin who can still act: the user would be the last. */
	private Mono<Void> keepsAnAdmin(AccountStore.StoredUser user) {
		if (!sessions.account(user).admin()) {
			return Mono.empty();
		}
		return store.activeAdmins(properties.admins())
			.filter(other -> !other.equals(user.id()))
			.hasElements()
			.flatMap(others -> others ? Mono.<Void>empty()
					: Mono.error(Refusal.conflict(null, "BestNode needs at least one other admin first")));
	}

	private static Mono<Void> notMe(Account admin, AccountStore.StoredUser user, String what) {
		return Objects.equals(admin.id(), user.id())
				? Mono.error(Refusal.conflict(null, "you cannot " + what + " yourself; close your account on the account page"))
				: Mono.empty();
	}

	private Mono<Void> revokeClients(AccountStore.StoredUser user) {
		return clients.clients(user.id())
			.doOnNext(client -> revocations.revoke(user.username() + "/" + client.name()))
			.then();
	}

	/** A mail to the user, if they have an address; a mail that cannot be sent does not stop what it tells. */
	private Mono<Void> mail(AccountStore.StoredUser user, String subject, String text) {
		if (user.email() == null) {
			return Mono.empty();
		}
		return mailer.send(user.email(), subject, text).onErrorResume(Refusal.class, error -> {
			LOG.warn("The mail \"{}\" to {} could not be sent: {}", subject, user.username(), error.getMessage());
			return Mono.empty();
		});
	}

	private UserSummary summary(AccountStore.UserRow row, Set<String> connected) {
		String prefix = row.username() + "/";
		int online = (int) connected.stream().filter(client -> client.startsWith(prefix)).count();
		boolean admin = !row.mustSetUp() && (row.adminFlag() || row.configuredAdmin()) && row.closedAt() == null;
		return new UserSummary(row.id(), row.username(), row.email(), row.state(), admin, row.configuredAdmin(),
				row.adminFlag(), row.createdAt(), row.lastActive(), row.clients(), online, row.owned(), row.closedAt());
	}

	// Views

	/**
	 * What closing an account would do, or did.
	 *
	 * @param tournaments the user's part in the tournaments and series
	 * @param books the books deleted and kept
	 * @param clients the clients deleted
	 */
	record Closure(UserTournaments.UserFootprint tournaments, UserBooks.BookCounts books, int clients) {
	}

	/**
	 * A user in the list.
	 *
	 * @param email private: only admins see it here; {@code null} for a closed account
	 * @param admin whether the user is an admin now
	 * @param configuredAdmin whether by {@code bestnode.account.admins}
	 * @param adminFlag whether by the account's own flag
	 * @param lastActive the last sign-in, session use or client connection, or {@code null}
	 * @param clients how many clients the user has
	 * @param connected how many of them are connected
	 * @param owned how many tournaments the user owns
	 */
	record UserSummary(UUID id, String username, String email, UserState state, boolean admin, boolean configuredAdmin,
			boolean adminFlag, Instant registered, Instant lastActive, int clients, int connected, int owned,
			Instant closedAt) {
	}

	/** A page of the list, with the number of users the filters let through. */
	record UserPage(List<UserSummary> users, long total, int page, int pageSize) {
	}

	/** A client on a user's page. */
	record ClientSummary(String name, String machine, Instant lastSeen, boolean connected) {
	}

	/**
	 * One user for the admins.
	 *
	 * @param blockedBy the admin who blocked the user, or {@code null}
	 * @param closedBy the admin who deleted the account, or {@code null} when its user closed it or it is open
	 * @param closure what closing the account would do now
	 */
	record UserDetail(UserSummary user, String blockedBy, Instant blockedAt, String blockNote, String closedBy,
			List<ClientSummary> clients, List<AccountStore.UserTournament> tournaments, List<AccountStore.UserSeries> series,
			Closure closure) {
	}

	/** An admin's change; a field left out stays. */
	record UserEdit(String username, String email, Boolean admin, Boolean confirmed) {
	}
}
