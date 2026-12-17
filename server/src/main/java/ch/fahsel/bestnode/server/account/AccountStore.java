package ch.fahsel.bestnode.server.account;

import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Users, their mail-link tokens, sessions and the site settings in PostgreSQL over R2DBC (F05). */
@Component
class AccountStore {

	private static final String USER_COLUMNS = "u.id, u.username, u.email, u.password_hash, u.confirmed_at, u.disabled, u.created_at, u.admin, u.must_set_up, u.language, u.detected_language";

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
				insert into app_user (id, username, email, password_hash, confirmed_at, disabled, created_at,
				                      detected_language)
				values (:id, :username, :email, :passwordHash, :confirmedAt, false, :createdAt, :detectedLanguage)
				""").bind("id", user.id()).bind("username", user.username()).bind("email", user.email())
			.bind("createdAt", user.createdAt());
		spec = user.detectedLanguage() == null ? spec.bindNull("detectedLanguage", String.class)
				: spec.bind("detectedLanguage", user.detectedLanguage());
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

	/** Confirms the account's address; {@code true} when it was not confirmed before. */
	Mono<Boolean> confirm(UUID id, Instant at) {
		return database.sql("update app_user set confirmed_at = :at where id = :id and confirmed_at is null")
			.bind("id", id)
			.bind("at", at)
			.fetch()
			.rowsUpdated()
			.map(rows -> rows > 0);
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

	// Closing and managing users (F42)

	/** Whether a username is taken, by an account (also a closed one) or as one an admin renamed away from. */
	Mono<Boolean> usernameTaken(String username) {
		return database.sql("""
				select exists (select 1 from app_user where lower(username) = lower(:name))
				    or exists (select 1 from retired_username where lower(name) = lower(:name)) as taken
				""").bind("name", username.strip()).map(row -> Boolean.TRUE.equals(row.get("taken", Boolean.class))).one();
	}

	/** Renames a user; the old name stays taken. */
	Mono<Void> rename(UUID id, String oldName, String newName, Instant at) {
		return database.sql("""
				insert into retired_username (name, user_id, retired_at) values (:name, :id, :at) on conflict do nothing
				""").bind("name", oldName).bind("id", id).bind("at", at).then()
			.then(database.sql("update app_user set username = :name where id = :id").bind("id", id).bind("name", newName)
				.then());
	}

	/** The user's language setting (F48): a language file's subtag, or {@code null} for the browser's. */
	Mono<Void> setLanguage(UUID id, String language) {
		var spec = database.sql("update app_user set language = :language where id = :id").bind("id", id);
		return (language == null ? spec.bindNull("language", String.class) : spec.bind("language", language)).then();
	}

	/** The language detected for the user at registration or sign-in (F48). */
	Mono<Void> setDetectedLanguage(UUID id, String language) {
		return database.sql("update app_user set detected_language = :language where id = :id")
			.bind("id", id)
			.bind("language", language)
			.then();
	}

	Mono<Void> setEmail(UUID id, String email) {
		return database.sql("update app_user set email = :email where id = :id").bind("id", id).bind("email", email).then();
	}

	Mono<Void> setAdmin(UUID id, boolean admin) {
		return database.sql("update app_user set admin = :admin where id = :id").bind("id", id).bind("admin", admin).then();
	}

	/** Blocks a user: no sign-in, no client; who, when and why are kept. */
	Mono<Void> block(UUID id, UUID by, String note, Instant at) {
		var spec = database.sql("""
				update app_user set disabled = true, blocked_at = :at, blocked_by = :by, block_note = :note where id = :id
				""").bind("id", id).bind("at", at);
		spec = by == null ? spec.bindNull("by", UUID.class) : spec.bind("by", by);
		return (note == null ? spec.bindNull("note", String.class) : spec.bind("note", note)).then();
	}

	Mono<Void> unblock(UUID id) {
		return database.sql("""
				update app_user set disabled = false, blocked_at = null, blocked_by = null, block_note = null
				where id = :id and closed_at is null
				""").bind("id", id).then();
	}

	/**
	 * Whether a user has left something under their name that others see (F42, ADR 0057): a game, an entry in a
	 * tournament that started, or a tournament of theirs that started.
	 */
	Mono<Boolean> hasHistory(UUID id, String username) {
		return database.sql("""
				with names as (select cast(:name as text) as name union select name from retired_username where user_id = :id)
				select exists (select 1 from game g
				        where split_part(g.white_client, '/', 1) in (select name from names)
				            or split_part(g.black_client, '/', 1) in (select name from names))
				    or exists (select 1 from tournament_entry e join tournament t on t.id = e.tournament_id
				        where t.started_at is not null and split_part(e.client, '/', 1) in (select name from names))
				    or exists (select 1 from tournament t where t.owner_id = :id and t.started_at is not null) as history
				""").bind("id", id).bind("name", username)
			.map(row -> Boolean.TRUE.equals(row.get("history", Boolean.class)))
			.one();
	}

	/**
	 * Makes a user a tombstone (ADR 0057): the row keeps its id and username, which stays taken; the address, the
	 * password, the mail tokens, the sessions and the clients go.
	 */
	Mono<Void> tombstone(UUID id, UUID by, Instant at) {
		var spec = database.sql("""
				update app_user set email = null, password_hash = null, disabled = true, admin = false, must_set_up = false,
				    closed_at = :at, closed_by = :by, blocked_at = null, blocked_by = null, block_note = null
				where id = :id
				""").bind("id", id).bind("at", at);
		return database.sql("delete from user_token where user_id = :id").bind("id", id).then()
			.then(database.sql("delete from user_session where user_id = :id").bind("id", id).then())
			.then(database.sql("delete from client where user_id = :id").bind("id", id).then())
			.then((by == null ? spec.bindNull("by", UUID.class) : spec.bind("by", by)).then());
	}

	/** Removes an account without history entirely; its username is free again. */
	Mono<Void> deleteUser(UUID id) {
		return database.sql("delete from app_user where id = :id").bind("id", id).then();
	}

	/** Disables a user at once, before the rest of closing it, so that no session or client starts meanwhile. */
	/**
	 * Takes the lock that serializes the changes which could leave BestNode without an admin (F42): held until the
	 * transaction ends, so that two admins who close, block or demote at the same time see each other's change.
	 */
	Mono<Void> lockAdmins() {
		return database.sql("select pg_advisory_xact_lock(4257)").then();
	}

	/** Deletes the user's confirmation and reset links, as when their address changes. */
	Mono<Void> deleteMailTokens(UUID id) {
		return database.sql("delete from user_token where user_id = :id").bind("id", id).then();
	}

	Mono<Void> disable(UUID id) {
		return database.sql("update app_user set disabled = true where id = :id").bind("id", id).then()
			.then(database.sql("delete from user_session where user_id = :id").bind("id", id).then());
	}

	/**
	 * The admins who can still act: not closed, not blocked, set up, by their flag or by their confirmed address on
	 * {@code bestnode.account.admins}.
	 */
	Flux<UUID> activeAdmins(List<String> configured) {
		return database.sql("""
				select id from app_user
				where closed_at is null and not disabled and not must_set_up
				    and (admin or (confirmed_at is not null and email = any(:admins)))
				""").bind("admins", configured.toArray(String[]::new)).map(row -> row.get("id", UUID.class)).all();
	}

	/** A page of the users for the admins' list, with what the list shows of each. */
	Flux<UserRow> users(UserQuery query, List<String> configured) {
		return database.sql(USER_ROW + " where " + query.where() + " order by " + query.order()
				+ " limit :limit offset :offset")
			.bind("pattern", query.pattern())
			.bind("admins", configured.toArray(String[]::new))
			.bind("limit", query.limit())
			.bind("offset", query.offset())
			.map(AccountStore::userRow)
			.all();
	}

	/** How many users the list's filters let through. */
	Mono<Long> countUsers(UserQuery query, List<String> configured) {
		var spec = database.sql("select count(*) as n from app_user u where " + query.where())
			.bind("pattern", query.pattern());
		if (query.adminsOnly()) {
			spec = spec.bind("admins", configured.toArray(String[]::new));
		}
		return spec.map(row -> row.get("n", Long.class)).one();
	}

	/** One user's row of the list. */
	Mono<UserRow> userRow(UUID id, List<String> configured) {
		return database.sql(USER_ROW + " where u.id = :id")
			.bind("id", id)
			.bind("admins", configured.toArray(String[]::new))
			.map(AccountStore::userRow)
			.one();
	}

	/** The tournaments a user owns or has an entry in, newest first, at most 100. */
	Flux<UserTournament> tournamentsOf(UUID id, String username) {
		return database.sql("""
				select t.id, t.name, t.status, t.owner_id = :id as owned,
				    (select count(*) from tournament_entry e
				        where e.tournament_id = t.id and split_part(e.client, '/', 1) = :name and e.status = 'active') as entries
				from tournament t
				where t.owner_id = :id or exists (select 1 from tournament_entry e
				    where e.tournament_id = t.id and split_part(e.client, '/', 1) = :name)
				order by t.created_at desc limit 100
				""").bind("id", id).bind("name", username)
			.map(row -> new UserTournament(row.get("id", UUID.class), row.get("name", String.class),
					row.get("status", String.class), Boolean.TRUE.equals(row.get("owned", Boolean.class)),
					row.get("entries", Long.class).intValue()))
			.all();
	}

	/** The series a user owns. */
	Flux<UserSeries> seriesOf(UUID id) {
		return database.sql("select id, name, state from series where owner_id = :id order by created_at")
			.bind("id", id)
			.map(row -> new UserSeries(row.get("id", UUID.class), row.get("name", String.class),
					row.get("state", String.class)))
			.all();
	}

	private static final String USER_ROW = """
			select u.id, u.username, u.email, u.confirmed_at, u.disabled, u.created_at, u.admin, u.must_set_up,
			    u.closed_at, u.blocked_at, u.block_note, cb.username as closed_by, bb.username as blocked_by,
			    (u.confirmed_at is not null and u.email = any(:admins)) as configured_admin,
			    greatest(u.last_active_at, (select max(c.last_seen_at) from client c where c.user_id = u.id)) as last_active,
			    (select count(*) from client c where c.user_id = u.id) as clients,
			    (select count(*) from tournament t where t.owner_id = u.id) as owned
			from app_user u left join app_user cb on cb.id = u.closed_by left join app_user bb on bb.id = u.blocked_by
			""";

	private static UserRow userRow(Readable row) {
		return new UserRow(row.get("id", UUID.class), row.get("username", String.class), row.get("email", String.class),
				row.get("confirmed_at", Instant.class), Boolean.TRUE.equals(row.get("disabled", Boolean.class)),
				row.get("created_at", Instant.class), Boolean.TRUE.equals(row.get("admin", Boolean.class)),
				Boolean.TRUE.equals(row.get("configured_admin", Boolean.class)),
				Boolean.TRUE.equals(row.get("must_set_up", Boolean.class)), row.get("closed_at", Instant.class),
				row.get("closed_by", String.class), row.get("blocked_at", Instant.class), row.get("blocked_by", String.class),
				row.get("block_note", String.class), row.get("last_active", Instant.class),
				row.get("clients", Long.class).intValue(), row.get("owned", Long.class).intValue());
	}

	/**
	 * What the users page shows of a user (F42).
	 *
	 * @param closedBy the admin who deleted the account, or {@code null} when its user closed it or it is open
	 * @param configuredAdmin whether the address is on {@code bestnode.account.admins}
	 * @param lastActive the last sign-in, session use or client connection, or {@code null}
	 * @param clients how many clients the user has
	 * @param owned how many tournaments the user owns
	 */
	record UserRow(UUID id, String username, String email, Instant confirmedAt, boolean disabled, Instant createdAt,
			boolean adminFlag, boolean configuredAdmin, boolean mustSetUp, Instant closedAt, String closedBy,
			Instant blockedAt, String blockedBy, String blockNote, Instant lastActive, int clients, int owned) {

		/** The state the list shows. */
		UserState state() {
			if (closedAt != null) {
				return UserState.CLOSED;
			}
			if (mustSetUp) {
				return UserState.SETTING_UP;
			}
			if (disabled) {
				return UserState.BLOCKED;
			}
			return confirmedAt == null ? UserState.UNCONFIRMED : UserState.ACTIVE;
		}
	}

	/** A tournament of a user's: owned, or with an entry of theirs. */
	record UserTournament(UUID id, String name, String status, boolean owned, int activeEntries) {
	}

	/** A series a user owns. */
	record UserSeries(UUID id, String name, String state) {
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
			.then()
			.then(active(userId, now));
	}

	/** Notes that the user was active at {@code at} (F42: the users page's last active). */
	Mono<Void> active(UUID userId, Instant at) {
		return database.sql("update app_user set last_active_at = :at where id = :id")
			.bind("id", userId)
			.bind("at", at)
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
			.then()
			.then(database.sql("""
					update app_user set last_active_at = :now where id = (select user_id from user_session where id = :id)
					""").bind("id", id).bind("now", now).then());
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

	Mono<Void> deleteSetting(String key) {
		return database.sql("delete from site_setting where key = :key").bind("key", key).then();
	}

	private static StoredUser user(Readable row) {
		return new StoredUser(row.get("id", UUID.class), row.get("username", String.class), row.get("email", String.class),
				row.get("password_hash", String.class), row.get("confirmed_at", Instant.class),
				Boolean.TRUE.equals(row.get("disabled", Boolean.class)), row.get("created_at", Instant.class),
				Boolean.TRUE.equals(row.get("admin", Boolean.class)), Boolean.TRUE.equals(row.get("must_set_up", Boolean.class)),
				row.get("language", String.class), row.get("detected_language", String.class));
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
	 * @param language the language the user chose, a language file's subtag, or {@code null} for the browser's (F48)
	 * @param detectedLanguage the language last detected for the user at registration or sign-in, or {@code null}
	 */
	record StoredUser(UUID id, String username, String email, String passwordHash, Instant confirmedAt, boolean disabled,
			Instant createdAt, boolean admin, boolean mustSetUp, String language, String detectedLanguage) {

		StoredUser(UUID id, String username, String email, String passwordHash, Instant confirmedAt, boolean disabled,
				Instant createdAt, boolean admin, boolean mustSetUp) {
			this(id, username, email, passwordHash, confirmedAt, disabled, createdAt, admin, mustSetUp, null, null);
		}

		/** A user who is neither an admin by the database nor the initial admin. */
		StoredUser(UUID id, String username, String email, String passwordHash, Instant confirmedAt, boolean disabled,
				Instant createdAt) {
			this(id, username, email, passwordHash, confirmedAt, disabled, createdAt, false, false);
		}

		boolean confirmed() {
			return confirmedAt != null;
		}

		/** The same user with another password hash. */
		StoredUser withPassword(String hash) {
			return new StoredUser(id, username, email, hash, confirmedAt, disabled, createdAt, admin, mustSetUp, language,
					detectedLanguage);
		}

		/** The same user with another e-mail address. */
		StoredUser withEmail(String address) {
			return new StoredUser(id, username, address, passwordHash, confirmedAt, disabled, createdAt, admin, mustSetUp,
					language, detectedLanguage);
		}

		/** The language of the mails that no request of the user triggers: the setting, else the last detected one. */
		String mailLanguage() {
			return language != null ? language : detectedLanguage;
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
