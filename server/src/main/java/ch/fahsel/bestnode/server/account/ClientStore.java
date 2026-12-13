package ch.fahsel.bestnode.server.account;

import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The users' clients and the device authorizations that create them, in PostgreSQL over R2DBC (F05). */
@Component
class ClientStore {

	private final DatabaseClient database;

	ClientStore(DatabaseClient database) {
		this.database = database;
	}

	// Clients

	Flux<StoredClient> clients(UUID userId) {
		return database.sql("""
				select id, name, token_hint, created_at, last_seen_at, last_engines::text as last_engines, machine
				from client where user_id = :user order by name
				""").bind("user", userId).map(ClientStore::client).all();
	}

	Mono<StoredClient> client(UUID userId, String name) {
		return database.sql("""
				select id, name, token_hint, created_at, last_seen_at, last_engines::text as last_engines, machine
				from client where user_id = :user and name = :name
				""").bind("user", userId).bind("name", name).map(ClientStore::client).one();
	}

	Mono<Long> count(UUID userId) {
		return database.sql("select count(*) as n from client where user_id = :user")
			.bind("user", userId)
			.map(row -> row.get("n", Long.class))
			.one();
	}

	Mono<Void> create(UUID id, UUID userId, String name, String tokenHash, String hint, Instant now) {
		return database.sql("""
				insert into client (id, user_id, name, token_hash, token_hint, created_at)
				values (:id, :user, :name, :hash, :hint, :now)
				""").bind("id", id).bind("user", userId).bind("name", name).bind("hash", tokenHash).bind("hint", hint)
			.bind("now", now)
			.then();
	}

	/** Replaces a client's token; whether there was such a client. */
	Mono<Boolean> replaceToken(UUID clientId, String tokenHash, String hint) {
		return database.sql("update client set token_hash = :hash, token_hint = :hint where id = :id")
			.bind("id", clientId)
			.bind("hash", tokenHash)
			.bind("hint", hint)
			.fetch()
			.rowsUpdated()
			.map(rows -> rows > 0);
	}

	Mono<Void> rename(UUID clientId, String name) {
		return database.sql("update client set name = :name where id = :id").bind("id", clientId).bind("name", name).then();
	}

	/** Sets or, with {@code null}, clears what a client's machine is (F18 part 2). */
	Mono<Void> machine(UUID clientId, String machine) {
		var update = database.sql("update client set machine = :machine where id = :id").bind("id", clientId);
		return (machine == null ? update.bindNull("machine", String.class) : update.bind("machine", machine)).then();
	}

	Mono<Void> delete(UUID clientId) {
		return database.sql("delete from client where id = :id").bind("id", clientId).then();
	}

	/** The client of a token, with its user. */
	Mono<ClientIdentity> byToken(String tokenHash) {
		return database.sql("""
				select c.id, c.name, u.username, u.disabled, u.confirmed_at
				from client c join app_user u on u.id = c.user_id where c.token_hash = :hash
				""").bind("hash", tokenHash)
			.map(row -> new ClientIdentity(row.get("id", UUID.class), row.get("username", String.class) + "/"
					+ row.get("name", String.class), Boolean.TRUE.equals(row.get("disabled", Boolean.class))
							|| row.get("confirmed_at", Instant.class) == null))
			.one();
	}

	/** Notes that a client connected or reported its engines (as JSON). */
	Mono<Void> seen(UUID clientId, Instant at, String enginesJson) {
		var spec = database.sql(enginesJson == null ? "update client set last_seen_at = :at where id = :id"
				: "update client set last_seen_at = :at, last_engines = cast(:engines as jsonb) where id = :id")
			.bind("id", clientId)
			.bind("at", at);
		return (enginesJson == null ? spec : spec.bind("engines", enginesJson)).then();
	}

	// Device authorizations

	Mono<Void> createAuthorization(UUID id, String deviceCodeHash, String userCode, String name, String software,
			Instant expiresAt) {
		var spec = database.sql("""
				insert into client_authorization (id, device_code_hash, user_code, proposed_name, software, expires_at)
				values (:id, :hash, :code, :name, :software, :expiresAt)
				""").bind("id", id).bind("hash", deviceCodeHash).bind("code", userCode).bind("name", name)
			.bind("expiresAt", expiresAt);
		return (software == null ? spec.bindNull("software", String.class) : spec.bind("software", software)).then();
	}

	Mono<Long> countPending(Instant now) {
		return database.sql("""
				select count(*) as n from client_authorization
				where approved_by is null and not denied and expires_at > :now
				""").bind("now", now).map(row -> row.get("n", Long.class)).one();
	}

	Mono<Long> deleteExpiredAuthorizations(Instant now) {
		return database.sql("delete from client_authorization where expires_at <= :now")
			.bind("now", now)
			.fetch()
			.rowsUpdated();
	}

	/** The authorization a user code names, while it waits for approval. */
	Mono<StoredAuthorization> pendingByUserCode(String userCode, Instant now) {
		return database.sql("select * from client_authorization where user_code = :code and approved_by is null "
				+ "and not denied and expires_at > :now")
			.bind("code", userCode)
			.bind("now", now)
			.map(ClientStore::authorization)
			.one();
	}

	Mono<StoredAuthorization> byDeviceCode(String deviceCodeHash) {
		return database.sql("select * from client_authorization where device_code_hash = :hash")
			.bind("hash", deviceCodeHash)
			.map(ClientStore::authorization)
			.one();
	}

	Mono<Void> approve(UUID id, UUID userId, UUID clientId) {
		return database.sql("update client_authorization set approved_by = :user, client_id = :client where id = :id "
				+ "and approved_by is null and not denied")
			.bind("id", id)
			.bind("user", userId)
			.bind("client", clientId)
			.fetch()
			.rowsUpdated()
			.flatMap(rows -> rows > 0 ? Mono.<Void>empty()
					: Mono.error(Refusal.conflict(null, "this code was approved or denied already")));
	}

	Mono<Void> deny(UUID id) {
		return database.sql("update client_authorization set denied = true where id = :id and approved_by is null")
			.bind("id", id)
			.fetch()
			.rowsUpdated()
			.flatMap(rows -> rows > 0 ? Mono.<Void>empty()
					: Mono.error(Refusal.conflict(null, "this code was approved already")));
	}

	/** Marks the token as handed out, once; whether this call did it. */
	Mono<Boolean> issue(UUID id) {
		return database.sql("update client_authorization set token_issued = true where id = :id and not token_issued")
			.bind("id", id)
			.fetch()
			.rowsUpdated()
			.map(rows -> rows > 0);
	}

	Mono<Void> polled(UUID id, Instant at) {
		return database.sql("update client_authorization set last_poll_at = :at where id = :id")
			.bind("id", id)
			.bind("at", at)
			.then();
	}

	private static StoredClient client(Readable row) {
		return new StoredClient(row.get("id", UUID.class), row.get("name", String.class), row.get("token_hint", String.class),
				row.get("created_at", Instant.class), row.get("last_seen_at", Instant.class),
				row.get("last_engines", String.class), row.get("machine", String.class));
	}

	private static StoredAuthorization authorization(Readable row) {
		return new StoredAuthorization(row.get("id", UUID.class), row.get("user_code", String.class),
				row.get("proposed_name", String.class), row.get("software", String.class),
				row.get("expires_at", Instant.class), row.get("approved_by", UUID.class), row.get("client_id", UUID.class),
				Boolean.TRUE.equals(row.get("denied", Boolean.class)),
				Boolean.TRUE.equals(row.get("token_issued", Boolean.class)), row.get("last_poll_at", Instant.class));
	}

	/**
	 * A client as stored.
	 *
	 * @param id the client
	 * @param name unique per user
	 * @param tokenHint the last four characters of its token, to tell tokens apart
	 * @param createdAt when it was created
	 * @param lastSeenAt when it last connected or reported its engines, or {@code null}
	 * @param lastEngines the engines it reported last, as JSON, or {@code null}
	 * @param machine what its machine is, in its user's words (F18 part 2), or {@code null}
	 */
	record StoredClient(UUID id, String name, String tokenHint, Instant createdAt, Instant lastSeenAt,
			String lastEngines, String machine) {
	}

	/**
	 * A device authorization (RFC 8628).
	 *
	 * @param id the authorization
	 * @param userCode {@code ABCD-EFGH}
	 * @param proposedName the client's name from its settings
	 * @param software the client's software and version, or {@code null}
	 * @param expiresAt when it expires
	 * @param approvedBy the user who approved it, or {@code null}
	 * @param clientId the client created by the approval, or {@code null}
	 * @param denied whether the user denied it
	 * @param tokenIssued whether the client has received its token
	 * @param lastPollAt the client's last poll, or {@code null}
	 */
	record StoredAuthorization(UUID id, String userCode, String proposedName, String software, Instant expiresAt,
			UUID approvedBy, UUID clientId, boolean denied, boolean tokenIssued, Instant lastPollAt) {
	}
}
