package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import ch.fahsel.bestnode.server.support.TestClient;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Closing one's own account and the admins' users page over HTTP (F42). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org" })
@ExtendWith(OutputCaptureExtension.class)
class UserManagementTests {

	private static final String PASSWORD = "Correct-Horse-9";

	private static final Duration WAIT = Duration.ofSeconds(10);

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private Throttle throttle;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry, "users");
	}

	@BeforeEach
	void admin() {
		throttle.clear();
		TestAccounts.user(database, "root");
		database.sql("update app_user set email = 'root@example.org' where username = 'root'").then().block(WAIT);
	}

	@Test
	void aUserClosesTheirAccountWithTheirPassword(CapturedOutput output) {
		UUID id = user("leaver");
		WebTestClient http = TestAccounts.http(port, database, "leaver");
		String token = clientToken(http, "laptop");
		UUID tournament = createTournament(http, "Leaver's cup");
		database.sql("""
				insert into opening_book (id, owner_id, owner, name, format, variant, shared, openings, skipped, uploaded_at)
				values (:id, :owner, 'leaver', 'Shared', 'epd', 'standard', true, 0, 0, :now)
				""").bind("id", UUID.randomUUID()).bind("owner", id).bind("now", Instant.now()).then().block(WAIT);

		http.get().uri("/api/account/closure").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.tournaments.ownedUnstarted").isEqualTo(1)
			.jsonPath("$.books.kept").isEqualTo(1)
			.jsonPath("$.clients").isEqualTo(1);

		try (var client = TestClient.connect(socket())) {
			client.send(new Hello(Version.current(), "test", null, token));
			assertThat(client.next(Hello.class, WAIT).name()).isEqualTo("leaver/laptop");

			http.post().uri("/api/account/closure").bodyValue(Map.of("password", "Wrong-Password-1")).exchange()
				.expectStatus().isUnauthorized();
			http.get().uri("/api/account").exchange().expectStatus().isOk();

			http.post().uri("/api/account/closure").bodyValue(Map.of("password", PASSWORD)).exchange()
				.expectStatus().isNoContent();
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
		http.get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		try (var again = TestClient.connect(socket())) {
			again.send(new Hello(Version.current(), "test", null, token));
			assertThat(again.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
		TestAccounts.http(port, database, "root").get().uri("/api/tournaments/" + tournament).exchange()
			.expectStatus().isNotFound();
		assertThat(output.getAll()).contains("Mail to leaver@example.org (log-only): BestNode: your account is closed");

		// a tombstone: the shared book keeps its name on the site
		Map<String, Object> row = database.sql("""
				select email, password_hash, closed_at, (select count(*) from client where user_id = :id) as clients,
				    (select count(*) from opening_book where owner_id is null and owner = 'leaver') as books
				from app_user where id = :id
				""").bind("id", id).fetch().one().block(WAIT);
		assertThat(row).containsEntry("email", null).containsEntry("password_hash", null).containsEntry("clients", 0L)
			.containsEntry("books", 1L);
		assertThat(row.get("closed_at")).isNotNull();
		signIn("leaver", PASSWORD).expectStatus().isUnauthorized();
		register("leaver", "new-leaver@example.org").expectStatus().isEqualTo(409);
	}

	@Test
	void anAccountWithoutHistoryGoesEntirelyAndItsNameIsFreeAgain() {
		user("fresh");
		TestAccounts.http(port, database, "fresh").post().uri("/api/account/closure").bodyValue(Map.of("password", PASSWORD))
			.exchange().expectStatus().isNoContent();
		assertThat(database.sql("select count(*) as n from app_user where username = 'fresh'")
			.map(row -> row.get("n", Long.class)).one().block(WAIT)).isZero();
		register("fresh", "fresh-again@example.org").expectStatus().isAccepted();
	}

	@Test
	void theLastAdminCannotLeaveAndNobodyBlocksOrDemotesThemselves() {
		UUID root = user("root");
		WebTestClient http = TestAccounts.http(port, database, "root");
		http.post().uri("/api/account/closure").bodyValue(Map.of("password", PASSWORD)).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.reason")
			.isEqualTo("BestNode needs at least one other admin first");
		http.post().uri("/api/admin/users/" + root + "/block").bodyValue(Map.of()).exchange().expectStatus().isEqualTo(409);
		http.delete().uri("/api/admin/users/" + root).exchange().expectStatus().isEqualTo(409);
		http.put().uri("/api/admin/users/" + root).bodyValue(Map.of("admin", false)).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.field").isEqualTo("admin");

		UUID flagged = user("flagged");
		http.put().uri("/api/admin/users/" + flagged).bodyValue(Map.of("admin", true)).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.user.admin").isEqualTo(true).jsonPath("$.user.adminFlag").isEqualTo(true);
		WebTestClient other = TestAccounts.http(port, database, "flagged");
		other.put().uri("/api/admin/users/" + flagged).bodyValue(Map.of("admin", false)).exchange()
			.expectStatus().isEqualTo(409);
		// with another admin, the flag goes
		http.put().uri("/api/admin/users/" + flagged).bodyValue(Map.of("admin", false)).exchange().expectStatus().isOk()
			.expectBody().jsonPath("$.user.admin").isEqualTo(false);
	}

	@Test
	void onlyAdminsSeeTheUsers() {
		user("plain");
		TestAccounts.http(port, database, "plain").get().uri("/api/admin/users").exchange().expectStatus().isForbidden();
		TestAccounts.http(port, database, null).get().uri("/api/admin/users").exchange().expectStatus().isUnauthorized();
		TestAccounts.http(port, database, "plain").delete().uri("/api/admin/users/" + UUID.randomUUID()).exchange()
			.expectStatus().isForbidden();
	}

	@Test
	void theListFindsFiltersSortsAndPages() {
		user("zelda");
		user("zack");
		UUID blocked = user("zoe");
		database.sql("update app_user set disabled = true where id = :id").bind("id", blocked).then().block(WAIT);
		WebTestClient http = TestAccounts.http(port, database, "root");
		http.get().uri("/api/admin/users?query=z&sort=username").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.total").isEqualTo(3)
			.jsonPath("$.pageSize").isEqualTo(50)
			.jsonPath("$.users[0].username").isEqualTo("zack")
			.jsonPath("$.users[2].username").isEqualTo("zoe")
			.jsonPath("$.users[2].state").isEqualTo("blocked")
			.jsonPath("$.users[0].email").isEqualTo("zack@example.org");
		http.get().uri("/api/admin/users?query=zoe@&state=blocked").exchange().expectBody()
			.jsonPath("$.total").isEqualTo(1);
		http.get().uri("/api/admin/users?query=z&sort=username&descending=true").exchange().expectBody()
			.jsonPath("$.users[0].username").isEqualTo("zoe");
		http.get().uri("/api/admin/users?admin=true").exchange().expectBody()
			.jsonPath("$.users[?(@.username == 'root')].configuredAdmin").isEqualTo(true)
			.jsonPath("$.users[?(@.username == 'zack')]").isEmpty();
		http.get().uri("/api/admin/users?state=nonsense").exchange().expectStatus().isBadRequest();
	}

	@Test
	void blockingEndsSessionsAndClientsUntilUnblocked(CapturedOutput output) {
		UUID id = user("rowdy");
		WebTestClient own = TestAccounts.http(port, database, "rowdy");
		String token = clientToken(own, "pc");
		WebTestClient http = TestAccounts.http(port, database, "root");
		try (var client = TestClient.connect(socket())) {
			client.send(new Hello(Version.current(), "test", null, token));
			assertThat(client.next(Hello.class, WAIT).name()).isEqualTo("rowdy/pc");
			http.post().uri("/api/admin/users/" + id + "/block").bodyValue(Map.of("note", "spam")).exchange()
				.expectStatus().isOk().expectBody()
				.jsonPath("$.user.state").isEqualTo("blocked")
				.jsonPath("$.blockedBy").isEqualTo("root")
				.jsonPath("$.blockNote").isEqualTo("spam");
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
		own.get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		signIn("rowdy", PASSWORD).expectStatus().isForbidden().expectBody().jsonPath("$.field").isEqualTo("blocked");
		signIn("rowdy", "Wrong-Password-1").expectStatus().isUnauthorized();
		assertThat(output.getAll()).contains("your account is blocked").contains("spam");

		http.post().uri("/api/admin/users/" + id + "/unblock").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.user.state").isEqualTo("active");
		signIn("rowdy", PASSWORD).expectStatus().isNoContent();
		try (var client = TestClient.connect(socket())) {
			client.send(new Hello(Version.current(), "test", null, token));
			assertThat(client.next(Hello.class, WAIT).name()).as("the token works again").isEqualTo("rowdy/pc");
		}
	}

	@Test
	void anAdminRenamesChangesTheAddressConfirmsAndSendsAResetLink(CapturedOutput output) {
		UUID id = user("oldname");
		user("taken");
		WebTestClient http = TestAccounts.http(port, database, "root");
		http.put().uri("/api/admin/users/" + id).bodyValue(Map.of("username", "taken")).exchange()
			.expectStatus().isEqualTo(409);
		http.put().uri("/api/admin/users/" + id).bodyValue(Map.of("username", "newname", "email", "new@example.org"))
			.exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.user.username").isEqualTo("newname")
			.jsonPath("$.user.email").isEqualTo("new@example.org");
		assertThat(output.getAll()).contains("Mail to oldname@example.org (log-only): BestNode: your e-mail address was changed");
		signIn("newname", PASSWORD).expectStatus().isNoContent();
		register("oldname", "someone@example.org").expectStatus().isEqualTo(409);

		UUID unconfirmed = user("pending");
		database.sql("update app_user set confirmed_at = null where id = :id").bind("id", unconfirmed).then().block(WAIT);
		http.get().uri("/api/admin/users?state=unconfirmed").exchange().expectBody()
			.jsonPath("$.users[?(@.username == 'pending')]").isNotEmpty();
		http.put().uri("/api/admin/users/" + unconfirmed).bodyValue(Map.of("confirmed", true)).exchange()
			.expectStatus().isOk().expectBody().jsonPath("$.user.state").isEqualTo("active");

		http.post().uri("/api/admin/users/" + id + "/password-reset").exchange().expectStatus().isAccepted();
		assertThat(output.getAll()).contains("Mail to new@example.org (log-only): BestNode: set your password");
		http.delete().uri("/api/admin/users/" + id + "/sessions").exchange().expectStatus().isNoContent();
	}

	@Test
	void anAdminDeletesAUserWhoIsThenListedAsClosed(CapturedOutput output) {
		UUID id = user("goner");
		database.sql("""
				insert into opening_book (id, owner_id, owner, name, format, variant, shared, openings, skipped, uploaded_at)
				values (:id, :owner, 'goner', 'Shared', 'epd', 'standard', true, 0, 0, :now)
				""").bind("id", UUID.randomUUID()).bind("owner", id).bind("now", Instant.now()).then().block(WAIT);
		WebTestClient http = TestAccounts.http(port, database, "root");
		http.delete().uri("/api/admin/users/" + id).exchange().expectStatus().isNoContent();
		assertThat(output.getAll()).contains("Mail to goner@example.org (log-only): BestNode: your account was deleted");
		http.get().uri("/api/admin/users?query=goner").exchange().expectBody().jsonPath("$.total").isEqualTo(0);
		http.get().uri("/api/admin/users?query=goner&state=closed").exchange().expectBody()
			.jsonPath("$.users[0].state").isEqualTo("closed")
			.jsonPath("$.users[0].email").doesNotExist();
		http.get().uri("/api/admin/users/" + id).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.closedBy").isEqualTo("root");
		http.post().uri("/api/admin/users/" + id + "/block").bodyValue(Map.of()).exchange().expectStatus().isEqualTo(409);
	}

	/** A confirmed user with {@link #PASSWORD}; its id. */
	private UUID user(String username) {
		UUID id = TestAccounts.user(database, username);
		String hash = "{argon2@v1}" + new Argon2PasswordEncoder(16, 32, 1, 19456, 2).encode(PASSWORD);
		database.sql("update app_user set password_hash = :hash where id = :id").bind("hash", hash).bind("id", id).then()
			.block(WAIT);
		return id;
	}

	private static String clientToken(WebTestClient http, String name) {
		return (String) http.post().uri("/api/account/clients").bodyValue(Map.of("name", name)).exchange()
			.expectStatus().isCreated().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody().get("token");
	}

	private static UUID createTournament(WebTestClient http, String name) {
		Map<String, Object> created = http.post().uri("/api/tournaments")
			.bodyValue(Map.of("name", name, "openSlots", 2)).exchange().expectStatus().is2xxSuccessful()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		return UUID.fromString((String) created.get("id"));
	}

	private WebTestClient.ResponseSpec signIn(String login, String password) {
		return TestAccounts.http(port, database, null).post().uri("/api/session")
			.bodyValue(Map.of("login", login, "password", password)).exchange();
	}

	private WebTestClient.ResponseSpec register(String username, String email) {
		TestAccounts.http(port, database, "root").put().uri("/api/site-settings").bodyValue(Map.of("registrationOpen", true))
			.exchange().expectStatus().isOk();
		return TestAccounts.http(port, database, null).post().uri("/api/account/registration")
			.bodyValue(Map.of("username", username, "email", email, "password", PASSWORD)).exchange();
	}

	private URI socket() {
		return URI.create("ws://localhost:" + port + "/ws/client");
	}
}
