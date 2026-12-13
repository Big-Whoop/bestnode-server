package ch.fahsel.bestnode.server.support;

import ch.fahsel.bestnode.server.account.Secrets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Users and clients written straight into the accounts database, for tests that need them as given (F05). */
public final class TestAccounts {

	private static final Duration WAIT = Duration.ofSeconds(5);

	private TestAccounts() {
	}

	/** A confirmed user without a password, unless it exists; its id. */
	public static UUID user(DatabaseClient database, String username) {
		UUID existing = database.sql("select id from app_user where username = :name")
			.bind("name", username)
			.map(row -> row.get("id", UUID.class))
			.one()
			.block(WAIT);
		if (existing != null) {
			return existing;
		}
		UUID id = UUID.randomUUID();
		database.sql("""
				insert into app_user (id, username, email, confirmed_at, disabled, created_at)
				values (:id, :name, :email, :now, false, :now)
				""").bind("id", id).bind("name", username).bind("email", username + "@example.org")
			.bind("now", Instant.now())
			.then()
			.block(WAIT);
		return id;
	}

	/** A session of the user, which lasts a day; the value of its cookie. */
	public static String session(DatabaseClient database, String username) {
		UUID user = user(database, username);
		String token = Secrets.random();
		Instant now = Instant.now();
		database.sql("""
				insert into user_session (id, user_id, token_hash, stay_signed_in, created_at, last_used_at, expires_at)
				values (:id, :user, :hash, true, :now, :now, :expires)
				""").bind("id", UUID.randomUUID()).bind("user", user).bind("hash", Secrets.hash(token)).bind("now", now)
			.bind("expires", now.plus(Duration.ofDays(1)))
			.then()
			.block(WAIT);
		return token;
	}

	/**
	 * A client for the HTTP API signed in as the user ({@code null} for a guest), with the CSRF cookie and header that
	 * the web UI sends.
	 */
	public static WebTestClient http(int port, DatabaseClient database, String username) {
		String csrf = UUID.randomUUID().toString();
		var builder = WebTestClient.bindToServer()
			.baseUrl("http://localhost:" + port)
			.responseTimeout(Duration.ofSeconds(10))
			.defaultCookie("XSRF-TOKEN", csrf)
			.defaultHeader("X-XSRF-TOKEN", csrf);
		if (username != null) {
			builder.defaultCookie("BESTNODE_SESSION", session(database, username));
		}
		return builder.build();
	}

	/** A client of the user with this token, unless it exists. */
	public static void client(DatabaseClient database, String username, String name, String token) {
		UUID user = user(database, username);
		database.sql("""
				insert into client (id, user_id, name, token_hash, token_hint, created_at)
				values (:id, :user, :name, :hash, :hint, :now) on conflict do nothing
				""").bind("id", UUID.randomUUID()).bind("user", user).bind("name", name)
			.bind("hash", Secrets.hash(token))
			.bind("hint", token.substring(token.length() - 4))
			.bind("now", Instant.now())
			.then()
			.block(WAIT);
	}
}
