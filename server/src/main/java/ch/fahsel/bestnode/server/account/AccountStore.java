package ch.fahsel.bestnode.server.account;

import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Users, their mail-link tokens, sessions and the site settings in PostgreSQL over R2DBC (F05). */
@Component
class AccountStore {

	private static final String USER_COLUMNS = "u.id, u.username, u.email, u.password_hash, u.confirmed_at, u.disabled, u.created_at, u.admin, u.must_set_up";

	private final DatabaseClient database;

	AccountStore(DatabaseClient database) {
		this.database = database;
	}

	// Users

	Mono<Long> countUsers() {
		return database.sql("select count(*) as n from app_user").map(row -> row.get("n", Long.class)).one();
	}

	/** A user by username, ignoring case, or by e-mail address. */
	Mono<StoredUser> userByLogin(String login) {
		return database.sql("select " + USER_COLUMNS
				+ " from app_user u where lower(u.username) = lower(:login) or u.email = lower(:login) limit 1")
			.bind("login", login.strip())
			.map(AccountStore::user)
			.one();
	}

	Mono<StoredUser> userById(UUID id) {
		return database.sql("select " + USER_COLUMNS + " from app_user u where u.id = :id")
			.bind("id", id)
			.map(AccountStore::user)
			.one();
	}

	Mono<StoredUser> userByEmail(String email) {
		return database.sql("select " + USER_COLUMNS + " from app_user u where u.email = :email")
			.bind("email", email)
			.map(AccountStore::user)
			.one();
	}

	Mono<StoredUser> userByUsername(String username) {
		return database.sql("select " + USER_COLUMNS + " from app_user u where lower(u.username) = lower(:username)")
			.bind("username", username)
			.map(AccountStore::user)
			.one();
	}

	/** Confirmed, enabled users whose name starts with the prefix, at most {@code limit}, in order. */
	Flux<String> usernames(String prefix, int limit) {
		String pattern = prefix.toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		return database.sql("""
				select username from app_user
				where lower(username) like :pattern and confirmed_at is not null and not disabled and not must_set_up
				order by username limit :limit
				""").bind("pattern", pattern).bind("limit", limit).map(row -> row.get("username", String.class)).all();
	}

	Mono<Void> createUser(StoredUser user) {
		var spec = database.sql("""
				insert into app_user (id, username, email, password_hash, confirmed_at, disabled, created_at)
				values (:id, :username, :email, :passwordHash, :confirmedAt, false, :createdAt)
				""").bind("id", user.id()).bind("username", user.username()).bind("email", user.email())
			.bind("createdAt", user.createdAt());
		spec = user.passwordHash() == null ? spec.bindNull("passwordHash", String.class)
				: spec.bind("passwordHash", user.passwordHash());
		spec = user.confirmedAt() == null ? spec.bindNull("confirmedAt", Instant.class)
				: spec.bind("confirmedAt", user.confirmedAt());
		return spec.then();
	}

	/** Creates the initial admin (F13): confirmed, an admin, without an e-mail address, to be set up. */
	Mono<Void> createInitialAdmin(UUID id, String username, String passwordHash, Instant now) {
		return database.sql("""
				insert into app_user (id, username, email, password_hash, confirmed_at, disabled, created_at, admin, must_set_up)
				values (:id, :username, null, :hash, :now, false, :now, true, true)
				""").bind("id", id).bind("username", username).bind("hash", passwordHash).bind("now", now).then();
	}

	/** The initial admin while it is not set up yet, or empty (F13). */
	Mono<StoredUser> userToSetUp() {
		return database.sql("select " + USER_COLUMNS + " from app_user u where u.must_set_up order by u.created_at limit 1")
			.map(AccountStore::user)
			.one();
	}

	/**
	 * Finishes the initial admin's setup: its username, address and password, and the address counts as confirmed;
	 * whether it was still to be set up, so that of two setups at the same time only one counts.
	 */
	Mono<Boolean> completeSetup(UUID id, String username, String email, String passwordHash, Instant now) {
		return database.sql("""
				update app_user set username = :username, email = :email, password_hash = :hash,
				    confirmed_at = coalesce(confirmed_at, :now), must_set_up = false
				where id = :id and must_set_up
				""").bind("id", id).bind("username", username).bind("email", email).bind("hash", passwordHash)
			.bind("now", now)
			.fetch()
			.rowsUpdated()
			.map(rows -> rows > 0);
	}

	Mono<Void> confirm(UUID id, Instant at) {
		return database.sql("update app_user set confirmed_at = :at where id = :id and confirmed_at is null")
			.bind("id", id)
			.bind("at", at)
			.then();
	}

	Mono<Void> setPassword(UUID id, String hash) {
		return database.sql("update app_user set password_hash = :hash where id = :id")
			.bind("id", id)
			.bind("hash", hash)
			.then();
	}

	/** Deletes the unconfirmed accounts created before {@code before}; their usernames are free again. */
	Mono<Long> deleteUnconfirmed(Instant before) {
		return database.sql("delete from app_user where confirmed_at is null and password_hash is not null and created_at < :before")
			.bind("before", before)
			.fetch()
			.rowsUpdated();
	}

	// Mail links

	/** Stores a new token of a purpose; the user's earlier tokens of that purpose stop working. */
	Mono<Void> createToken(UUID userId, String purpose, String hash, Instant expiresAt) {
		return database.sql("delete from user_token where user_id = :user and purpose = :purpose")
			.bind("user", userId)
			.bind("purpose", purpose)
			.then()
			.then(database.sql("""
					insert into user_token (id, user_id, purpose, token_hash, expires_at)
					values (:id, :user, :purpose, :hash, :expiresAt)
					""").bind("id", UUID.randomUUID()).bind("user", userId).bind("purpose", purpose).bind("hash", hash)
				.bind("expiresAt", expiresAt)
				.then());
	}

	/** The user of a valid token, without using it up, or empty. */
	Mono<UUID> peekToken(String purpose, String hash, Instant now) {
		return database.sql("""
				select user_id from user_token
				where token_hash = :hash and purpose = :purpose and used_at is null and expires_at > :now
				""").bind("now", now).bind("hash", hash).bind("purpose", purpose)
			.map(row -> row.get("user_id", UUID.class))
			.one();
	}

	/** Uses up a valid token once; the user it belongs to, or empty. */
	Mono<UUID> useToken(String purpose, String hash, Instant now) {
		return database.sql("""
				update user_token set used_at = :now
				where token_hash = :hash and purpose = :purpose and used_at is null and expires_at > :now
				returning user_id
				""").bind("now", now).bind("hash", hash).bind("purpose", purpose)
			.map(row -> row.get("user_id", UUID.class))
			.one();
	}

	// Sessions

	Mono<Void> createSession(UUID id, UUID userId, String hash, boolean staySignedIn, Instant now, Instant expiresAt) {
		return database.sql("""
				insert into user_session (id, user_id, token_hash, stay_signed_in, created_at, last_used_at, expires_at)
				values (:id, :user, :hash, :stay, :now, :now, :expiresAt)
				""").bind("id", id).bind("user", userId).bind("hash", hash).bind("stay", staySignedIn).bind("now", now)
			.bind("expiresAt", expiresAt)
			.then();
	}

	/** A session that has not expired, of a confirmed user who is not disabled. */
	Mono<StoredSession> session(String hash, Instant now) {
		return database.sql("select s.id as session_id, s.stay_signed_in, s.last_used_at, " + USER_COLUMNS + """
				 from user_session s join app_user u on u.id = s.user_id
				where s.token_hash = :hash and s.expires_at > :now and not u.disabled and u.confirmed_at is not null
				""").bind("hash", hash).bind("now", now)
			.map(row -> new StoredSession(row.get("session_id", UUID.class), user(row),
					Boolean.TRUE.equals(row.get("stay_signed_in", Boolean.class)), row.get("last_used_at", Instant.class)))
			.one();
	}

	Mono<Void> touchSession(UUID id, Instant now, Instant expiresAt) {
		return database.sql("update user_session set last_used_at = :now, expires_at = :expiresAt where id = :id")
			.bind("id", id)
			.bind("now", now)
			.bind("expiresAt", expiresAt)
			.then();
	}

	Mono<Void> deleteSession(String hash) {
		return database.sql("delete from user_session where token_hash = :hash").bind("hash", hash).then();
	}

	/** Deletes the user's sessions, except one, if given. */
	Mono<Void> deleteSessions(UUID userId, UUID except) {
		if (except == null) {
			return database.sql("delete from user_session where user_id = :user").bind("user", userId).then();
		}
		return database.sql("delete from user_session where user_id = :user and id <> :except")
			.bind("user", userId)
			.bind("except", except)
			.then();
	}

	Mono<Long> deleteExpiredSessions(Instant now) {
		return database.sql("delete from user_session where expires_at <= :now").bind("now", now).fetch().rowsUpdated();
	}

	// Site settings

	Mono<String> setting(String key) {
		return database.sql("select value from site_setting where key = :key")
			.bind("key", key)
			.map(row -> row.get("value", String.class))
			.one();
	}

	Mono<Void> putSetting(String key, String value, UUID by, Instant at) {
		var spec = database.sql("""
				insert into site_setting (key, value, updated_by, updated_at) values (:key, :value, :by, :at)
				on conflict (key) do update set value = excluded.value, updated_by = excluded.updated_by,
				    updated_at = excluded.updated_at
				""").bind("key", key).bind("value", value).bind("at", at);
		return (by == null ? spec.bindNull("by", UUID.class) : spec.bind("by", by)).then();
	}

	private static StoredUser user(Readable row) {
		return new StoredUser(row.get("id", UUID.class), row.get("username", String.class), row.get("email", String.class),
				row.get("password_hash", String.class), row.get("confirmed_at", Instant.class),
				Boolean.TRUE.equals(row.get("disabled", Boolean.class)), row.get("created_at", Instant.class),
				Boolean.TRUE.equals(row.get("admin", Boolean.class)), Boolean.TRUE.equals(row.get("must_set_up", Boolean.class)));
	}

	/**
	 * A user as stored.
	 *
	 * @param id the user
	 * @param username public
	 * @param email private, lower-case
	 * @param passwordHash {@code {id}hash}, or {@code null} for an account without a password
	 * @param confirmedAt when the address was confirmed, or {@code null}
	 * @param disabled whether the user may no longer sign in or connect clients
	 * @param createdAt when the account was registered
	 * @param admin whether the account itself is an admin, besides {@code bestnode.account.admins} (F13)
	 * @param mustSetUp whether it is the initial admin before its setup (F13)
	 */
	record StoredUser(UUID id, String username, String email, String passwordHash, Instant confirmedAt, boolean disabled,
			Instant createdAt, boolean admin, boolean mustSetUp) {

		/** A user who is neither an admin by the database nor the initial admin. */
		StoredUser(UUID id, String username, String email, String passwordHash, Instant confirmedAt, boolean disabled,
				Instant createdAt) {
			this(id, username, email, passwordHash, confirmedAt, disabled, createdAt, false, false);
		}

		boolean confirmed() {
			return confirmedAt != null;
		}
	}

	/**
	 * A session with its user.
	 *
	 * @param id the session
	 * @param user its user
	 * @param staySignedIn whether it lasts 30 days after its last use rather than 12 hours
	 * @param lastUsedAt when it was last written as used
	 */
	record StoredSession(UUID id, StoredUser user, boolean staySignedIn, Instant lastUsedAt) {
	}
}
