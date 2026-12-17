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
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseCookie;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;

/** Registration, confirmation, sign-in, sessions, passwords, clients and device authorization over HTTP (F05). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org" })
@ExtendWith(OutputCaptureExtension.class)
class AccountApiTests {

	static final String PASSWORD = "Correct-Horse-9";

	private static final Duration WAIT = Duration.ofSeconds(10);

	private static final Pattern CONFIRM = Pattern.compile("/confirm#token=([A-Za-z0-9_-]+)");

	private static final Pattern RESET = Pattern.compile("/reset#token=([A-Za-z0-9_-]+)");

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private Throttle throttle;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@BeforeEach
	void open() {
		throttle.clear();
		TestAccounts.user(database, "root");
		database.sql("update app_user set email = 'root@example.org' where username = 'root'").then().block(WAIT);
		TestAccounts.http(port, database, "root")
			.put()
			.uri("/api/site-settings")
			.bodyValue(Map.of("registrationOpen", true))
			.exchange()
			.expectStatus()
			.isOk();
	}

	@Test
	void registrationIsClosedByDefaultAndOpenedByAnAdmin() {
		TestAccounts.http(port, database, "root").put().uri("/api/site-settings").bodyValue(Map.of("registrationOpen", false))
			.exchange().expectStatus().isOk();
		guest().get().uri("/api/site").exchange().expectBody()
			.jsonPath("$.registrationOpen").isEqualTo(false)
			.jsonPath("$.tablebasePieces").isEqualTo(0)
			// F25: the Play page's links
			.jsonPath("$.siteUrl").isEqualTo("http://localhost:8080")
			.jsonPath("$.clientDownloadUrl").isEqualTo("https://github.com/Big-Whoop/bestnode-client/releases/latest")
			.jsonPath("$.sourceUrl").isEqualTo("https://github.com/Big-Whoop/bestnode-server")
			.jsonPath("$.clientSetupUrl").isEqualTo("http://localhost:8357/#/setup")
			.jsonPath("$.clientComposeUrl")
			.isEqualTo("https://github.com/Big-Whoop/bestnode-client/releases/latest/download/compose.yaml")
			.jsonPath("$.clientContainerDocsUrl")
			.isEqualTo("https://github.com/Big-Whoop/bestnode-client#with-docker-or-podman");
		guest().get().uri("/play").exchange().expectStatus().isOk();
		register("closed", "closed@example.org", PASSWORD).expectStatus().isForbidden();

		TestAccounts.http(port, database, "someone").put().uri("/api/site-settings")
			.bodyValue(Map.of("registrationOpen", true)).exchange().expectStatus().isForbidden();
		guest().get().uri("/api/site-settings").exchange().expectStatus().isUnauthorized();
		TestAccounts.http(port, database, "root").put().uri("/api/site-settings").bodyValue(Map.of("registrationOpen", true))
			.exchange().expectStatus().isOk().expectBody().jsonPath("$.registrationOpen").isEqualTo(true);
		guest().get().uri("/api/site").exchange().expectBody().jsonPath("$.registrationOpen").isEqualTo(true);
	}

	@Test
	void registersConfirmsOnceAndSignsIn(CapturedOutput output) {
		register("anna", "Anna@Example.org", PASSWORD).expectStatus().isAccepted();
		String token = mailed(output, CONFIRM, "anna@example.org");
		assertThat(mails(output, "anna@example.org")).isEqualTo(1);

		signIn("anna", "Wrong-Password-1").expectStatus().isUnauthorized();
		signIn("anna", PASSWORD).expectStatus().isForbidden().expectBody().jsonPath("$.field").isEqualTo("confirmation");

		EntityExchangeResult<byte[]> confirmed = guest().post().uri("/api/account/confirmation")
			.bodyValue(Map.of("token", token)).exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.username").isEqualTo("anna")
			.returnResult();
		assertThat(confirmed.getResponseCookies().getFirst("BESTNODE_SESSION")).isNotNull();
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", token)).exchange()
			.expectStatus().isBadRequest();

		ResponseCookie cookie = signIn("anna@example.org", PASSWORD).expectStatus().isNoContent()
			.expectBody().returnResult().getResponseCookies().getFirst("BESTNODE_SESSION");
		assertThat(cookie.isHttpOnly()).isTrue();
		assertThat(cookie.getSameSite()).isEqualTo("Lax");
		assertThat(cookie.isSecure()).as("an http site").isFalse();
		assertThat(cookie.getMaxAge()).as("stay signed in by default").isEqualTo(Duration.ofDays(30));
		withSession(cookie.getValue()).get().uri("/api/account").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.username").isEqualTo("anna")
			.jsonPath("$.email").isEqualTo("anna@example.org")
			.jsonPath("$.admin").isEqualTo(false);
		guest().get().uri("/api/account").exchange().expectStatus().isUnauthorized();

		String hash = database.sql("select password_hash from app_user where username = 'anna'")
			.map(row -> row.get("password_hash", String.class)).one().block(WAIT);
		assertThat(hash).startsWith("{argon2@v1}$argon2id$");
	}

	@Test
	void aConfirmationLinkExpiresAfter24Hours(CapturedOutput output) {
		register("late", "late@example.org", PASSWORD).expectStatus().isAccepted();
		String token = mailed(output, CONFIRM, "late@example.org");
		database.sql("update user_token set expires_at = :past where token_hash = :hash")
			.bind("past", Instant.now().minusSeconds(1)).bind("hash", Secrets.hash(token)).then().block(WAIT);

		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", token)).exchange()
			.expectStatus().isBadRequest();
		guest().post().uri("/api/account/confirmation/resend").bodyValue(Map.of("email", "late@example.org")).exchange()
			.expectStatus().isAccepted();
		String again = mailed(output, CONFIRM, "late@example.org");
		assertThat(again).isNotEqualTo(token);
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", again)).exchange()
			.expectStatus().isOk();
	}

	@Test
	void aKnownAddressGetsTheSameAnswerAndATakenUsernameA409(CapturedOutput output) {
		TestAccounts.user(database, "known");
		register("someone-else", "known@example.org", PASSWORD).expectStatus().isAccepted();
		assertThat(output.getAll()).contains("you already have an account");
		register("known", "other@example.org", PASSWORD).expectStatus().isEqualTo(409);
		register("x", "x@example.org", PASSWORD).expectStatus().isBadRequest().expectBody().jsonPath("$.field")
			.isEqualTo("username");
		register("admin", "a@example.org", PASSWORD).expectStatus().isBadRequest();
		register("noat", "no-address", PASSWORD).expectStatus().isBadRequest().expectBody().jsonPath("$.field")
			.isEqualTo("email");
	}

	@Test
	void refusesPasswordsThatBreakARule() {
		for (String weak : List.of("Short-1a", "lowercase-only-1", "UPPERCASE-ONLY-1", "No-Digits-Here", "NoOtherChar123",
				"Ruler-ruler-1-x")) {
			throttle.clear();
			register("ruler", "ruler@example.org", weak).expectStatus().isBadRequest().expectBody().jsonPath("$.field")
				.isEqualTo("password");
		}
	}

	@Test
	void anOlderHashStillSignsInAndIsReplaced() {
		TestAccounts.user(database, "elder");
		String old = "{argon2}" + Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8().encode(PASSWORD);
		database.sql("update app_user set password_hash = :hash where username = 'elder'").bind("hash", old).then()
			.block(WAIT);

		signIn("elder", PASSWORD).expectStatus().isNoContent();

		String hash = database.sql("select password_hash from app_user where username = 'elder'")
			.map(row -> row.get("password_hash", String.class)).one().block(WAIT);
		assertThat(hash).startsWith("{argon2@v1}$argon2id$");
	}

	@Test
	void everyFailureIsTheSame401AndTheEleventhA429() {
		TestAccounts.user(database, "guarded");
		setPassword("guarded", PASSWORD);
		TestAccounts.user(database, "disabled");
		setPassword("disabled", PASSWORD);
		database.sql("update app_user set disabled = true where username = 'disabled'").then().block(WAIT);

		String wrong = signIn("guarded", "Wrong-Password-1").expectStatus().isUnauthorized().expectBody(String.class)
			.returnResult().getResponseBody();
		assertThat(signIn("nobody-at-all", PASSWORD).expectStatus().isUnauthorized().expectBody(String.class).returnResult()
			.getResponseBody()).isEqualTo(wrong);
		assertThat(signIn("disabled", "Wrong-Password-2").expectStatus().isUnauthorized().expectBody(String.class)
			.returnResult().getResponseBody()).isEqualTo(wrong);
		// F42: only the right password learns that the account is blocked
		signIn("disabled", PASSWORD).expectStatus().isForbidden().expectBody().jsonPath("$.field").isEqualTo("blocked");
		for (int i = 4; i <= 10; i++) {
			signIn("guarded", "Wrong-Password-" + i).expectStatus().isUnauthorized();
		}
		signIn("guarded", PASSWORD).expectStatus().isEqualTo(429).expectHeader().exists("Retry-After");
	}

	@Test
	void behindTheProxyFailedSignInsCountPerVisitorNotForTheWholeSite() {
		for (int i = 1; i <= 10; i++) {
			signInFrom("203.0.113.7", "stranger-" + i).expectStatus().isUnauthorized();
		}
		signInFrom("203.0.113.7", "stranger-11").expectStatus().isEqualTo(429);
		// The tests reach the server from loopback, a trusted proxy by default: another visitor is not locked out.
		signInFrom("198.51.100.4", "stranger-12").expectStatus().isUnauthorized();
		signIn("stranger-13", PASSWORD).expectStatus().isUnauthorized();
	}

	@Test
	void theAccountsOwnPagesAnswerAGuestWith401() {
		guest().get().uri("/api/account/clients").exchange().expectStatus().isUnauthorized();
		guest().post().uri("/api/account/clients").bodyValue(Map.of("name", "laptop")).exchange()
			.expectStatus().isUnauthorized();
		guest().post().uri("/api/account/clients/laptop/token").exchange().expectStatus().isUnauthorized();
		guest().put().uri("/api/account/clients/laptop").bodyValue(Map.of("name", "desktop")).exchange()
			.expectStatus().isUnauthorized();
		guest().put().uri("/api/account/clients/laptop/machine").bodyValue(Map.of("machine", "Ryzen")).exchange()
			.expectStatus().isUnauthorized();
		guest().delete().uri("/api/account/clients/laptop").exchange().expectStatus().isUnauthorized();
		guest().delete().uri("/api/account/sessions").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void aStateChangingRequestWithoutTheCsrfHeaderIsRefused() {
		WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build()
			.post().uri("/api/session").bodyValue(Map.of("login", "x", "password", "y")).exchange()
			.expectStatus().isForbidden();
		guest().get().uri("/api/site").exchange().expectStatus().isOk().expectHeader().exists("Content-Security-Policy")
			.expectHeader().valueEquals("X-Frame-Options", "DENY");
		assertThat(WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build().get().uri("/api/site")
			.exchange().expectBody().returnResult().getResponseCookies().getFirst("XSRF-TOKEN"))
			.as("the UI reads it from the cookie").isNotNull();
	}

	@Test
	void aSessionWithoutStaySignedInEndsWithTheBrowserAndAfter12Hours() {
		TestAccounts.user(database, "brief");
		setPassword("brief", PASSWORD);
		ResponseCookie cookie = guest().post().uri("/api/session")
			.bodyValue(Map.of("login", "brief", "password", PASSWORD, "staySignedIn", false)).exchange()
			.expectStatus().isNoContent().expectBody().returnResult().getResponseCookies().getFirst("BESTNODE_SESSION");
		assertThat(cookie.getMaxAge().isNegative()).as("a browser session cookie").isTrue();
		Instant expires = database.sql("select expires_at from user_session where token_hash = :hash")
			.bind("hash", Secrets.hash(cookie.getValue())).map(row -> row.get("expires_at", Instant.class)).one().block(WAIT);
		assertThat(expires).isBetween(Instant.now().plus(Duration.ofHours(11)), Instant.now().plus(Duration.ofHours(13)));

		database.sql("update user_session set expires_at = :past where token_hash = :hash")
			.bind("past", Instant.now().minusSeconds(1)).bind("hash", Secrets.hash(cookie.getValue())).then().block(WAIT);
		withSession(cookie.getValue()).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void signsOutHereAndEverywhere() {
		TestAccounts.user(database, "leaver");
		String first = TestAccounts.session(database, "leaver");
		String second = TestAccounts.session(database, "leaver");
		withSession(first).delete().uri("/api/session").exchange().expectStatus().isNoContent();
		withSession(first).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		withSession(second).get().uri("/api/account").exchange().expectStatus().isOk();

		String third = TestAccounts.session(database, "leaver");
		withSession(second).delete().uri("/api/account/sessions").exchange().expectStatus().isNoContent();
		withSession(second).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		withSession(third).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
	}

	@Test
	void aPersistentSessionAndItsCookieAreRenewedWhenUsed() {
		TestAccounts.user(database, "regular");
		String session = TestAccounts.session(database, "regular");
		assertThat(withSession(session).get().uri("/api/account").exchange().expectStatus().isOk()
			.returnResult(String.class).getResponseCookies().get("BESTNODE_SESSION")).as("touched within the hour").isNull();
		database.sql("update user_session set last_used_at = :then where token_hash = :hash")
			.bind("then", Instant.now().minus(Duration.ofHours(2))).bind("hash", Secrets.hash(session)).then().block(WAIT);

		var cookies = withSession(session).get().uri("/api/account").exchange().expectStatus().isOk()
			.returnResult(String.class).getResponseCookies().get("BESTNODE_SESSION");
		assertThat(cookies).isNotNull();
		assertThat(cookies.getFirst().getValue()).isEqualTo(session);
		assertThat(cookies.getFirst().getMaxAge()).isEqualTo(Duration.ofDays(30));
		Instant expires = database.sql("select expires_at from user_session where token_hash = :hash")
			.bind("hash", Secrets.hash(session)).map(row -> row.get("expires_at", Instant.class)).one().block(WAIT);
		assertThat(expires).isAfter(Instant.now().plus(Duration.ofDays(29)));
	}

	@Test
	void whoeverOwnsTheAddressTakesBackAnAccountSomeoneElseRegisteredWithIt(CapturedOutput output) {
		register("squatter", "victim@example.org", PASSWORD).expectStatus().isAccepted();
		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "victim@example.org")).exchange()
			.expectStatus().isAccepted();
		String token = mailed(output, RESET, "victim@example.org");
		guest().put().uri("/api/account/password-reset").bodyValue(Map.of("token", token, "password", "Victims-Own-Pass-7"))
			.exchange().expectStatus().isOk();
		signIn("victim@example.org", "Victims-Own-Pass-7").expectStatus().isNoContent();
		signIn("victim@example.org", PASSWORD).expectStatus().isUnauthorized();
	}

	@Test
	void resetsAPasswordOnceWithinAnHourAndEndsEarlierSessions(CapturedOutput output) {
		TestAccounts.user(database, "forgetful");
		setPassword("forgetful", PASSWORD);
		String before = TestAccounts.session(database, "forgetful");

		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "unknown@example.org")).exchange()
			.expectStatus().isAccepted();
		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "forgetful@example.org")).exchange()
			.expectStatus().isAccepted();
		String token = mailed(output, RESET, "forgetful@example.org");

		guest().put().uri("/api/account/password-reset").bodyValue(Map.of("token", token, "password", "short"))
			.exchange().expectStatus().isBadRequest();
		guest().put().uri("/api/account/password-reset").bodyValue(Map.of("token", token, "password", "New-Password-42"))
			.exchange().expectStatus().isOk().expectBody().jsonPath("$.username").isEqualTo("forgetful");
		guest().put().uri("/api/account/password-reset").bodyValue(Map.of("token", token, "password", "New-Password-43"))
			.exchange().expectStatus().isBadRequest();
		withSession(before).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		signIn("forgetful", "New-Password-42").expectStatus().isNoContent();

		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "forgetful@example.org")).exchange()
			.expectStatus().isAccepted();
		String late = mailed(output, RESET, "forgetful@example.org");
		database.sql("update user_token set expires_at = :past where token_hash = :hash")
			.bind("past", Instant.now().minusSeconds(1)).bind("hash", Secrets.hash(late)).then().block(WAIT);
		guest().put().uri("/api/account/password-reset").bodyValue(Map.of("token", late, "password", "New-Password-44"))
			.exchange().expectStatus().isBadRequest();
	}

	@Test
	void changesThePasswordAndEndsTheOtherSessions() {
		TestAccounts.user(database, "changer");
		setPassword("changer", PASSWORD);
		String here = TestAccounts.session(database, "changer");
		String elsewhere = TestAccounts.session(database, "changer");

		withSession(here).put().uri("/api/account/password").bodyValue(Map.of("current", "Wrong-1-x", "password", "Other-Password-7"))
			.exchange().expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("current");
		withSession(here).put().uri("/api/account/password").bodyValue(Map.of("current", PASSWORD, "password", "Other-Password-7"))
			.exchange().expectStatus().isNoContent();
		withSession(here).get().uri("/api/account").exchange().expectStatus().isOk();
		withSession(elsewhere).get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		signIn("changer", "Other-Password-7").expectStatus().isNoContent();
	}

	@Test
	void aClientTokenSignsInAsUserSlashClientUntilANewOneReplacesIt() {
		TestAccounts.user(database, "owner");
		WebTestClient http = TestAccounts.http(port, database, "owner");
		Map<String, Object> created = http.post().uri("/api/account/clients").bodyValue(Map.of("name", "laptop")).exchange()
			.expectStatus().isCreated().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		String token = (String) created.get("token");
		assertThat(token).startsWith("bn_").hasSize(46);
		assertThat(created.get("name")).isEqualTo("owner/laptop");
		http.post().uri("/api/account/clients").bodyValue(Map.of("name", "laptop")).exchange().expectStatus().isEqualTo(409);
		http.post().uri("/api/account/clients").bodyValue(Map.of("name", "a/b")).exchange().expectStatus().isBadRequest();
		http.get().uri("/api/account/clients").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$[0].name").isEqualTo("laptop")
			.jsonPath("$[0].tokenHint").isEqualTo(token.substring(token.length() - 4))
			.jsonPath("$[0].token").doesNotExist();
		String hash = database.sql("select token_hash from client where name = 'laptop'")
			.map(row -> row.get("token_hash", String.class)).one().block(WAIT);
		assertThat(hash).isEqualTo(Secrets.hash(token)).doesNotContain(token);

		try (var client = TestClient.connect(socket())) {
			client.send(new Hello(Version.current(), "test", "ignored", token));
			assertThat(client.next(Hello.class, WAIT).name()).isEqualTo("owner/laptop");

			String renewed = (String) http.post().uri("/api/account/clients/laptop/token").exchange().expectStatus().isOk()
				.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
				}).returnResult().getResponseBody().get("token");
			assertThat(renewed).isNotEqualTo(token);
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
		try (var old = TestClient.connect(socket())) {
			old.send(new Hello(Version.current(), "test", null, token));
			assertThat(old.closeStatus(WAIT).getCode()).isEqualTo(4001);
		}
		try (var client = TestClient.connect(socket())) {
			client.send(new Hello(Version.current(), "test", null, current(http)));
			assertThat(client.next(Hello.class, WAIT).name()).isEqualTo("owner/laptop");
			http.put().uri("/api/account/clients/laptop").bodyValue(Map.of("name", "desktop")).exchange()
				.expectStatus().isNoContent();
			// a renamed client comes back by itself under its new name: not a refusal
			assertThat(client.closeStatus(WAIT).getCode()).isEqualTo(1012);
		}
		http.delete().uri("/api/account/clients/desktop").exchange().expectStatus().isNoContent();
		http.get().uri("/api/account/clients").exchange().expectBody().jsonPath("$.length()").isEqualTo(0);
	}

	@Test
	void aClientDescribesItsMachineForTheRankings() {
		TestAccounts.user(database, "racer");
		WebTestClient http = TestAccounts.http(port, database, "racer");
		http.post().uri("/api/account/clients").bodyValue(Map.of("name", "ryzen")).exchange().expectStatus().isCreated();

		http.put().uri("/api/account/clients/ryzen/machine").bodyValue(Map.of("machine", "  Ryzen 9 9950X, 64 GB ")).exchange()
			.expectStatus().isNoContent();
		http.get().uri("/api/account/clients").exchange().expectBody().jsonPath("$[0].machine").isEqualTo("Ryzen 9 9950X, 64 GB");
		http.put().uri("/api/account/clients/ryzen/machine").bodyValue(Map.of("machine", "x".repeat(101))).exchange()
			.expectStatus().isBadRequest();
		http.put().uri("/api/account/clients/laptop/machine").bodyValue(Map.of("machine", "x")).exchange()
			.expectStatus().isNotFound();
		http.put().uri("/api/account/clients/ryzen/machine").bodyValue(Map.of("machine", " ")).exchange()
			.expectStatus().isNoContent();
		http.get().uri("/api/account/clients").exchange().expectBody().jsonPath("$[0].machine").doesNotExist();

		http.get().uri("/api/rankings/standard").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.variant").isEqualTo("standard")
			.jsonPath("$.setups").isArray()
			.jsonPath("$.users").isArray();
		http.get().uri("/api/rankings/shogi").exchange().expectStatus().isNotFound();
		http.get().uri("/api/rankings/standard/setups/racer/ryzen/sf").exchange().expectStatus().isNotFound();
		// F51: periods
		http.get().uri("/api/rankings/standard?period=month&at=2099-01").exchange().expectStatus().isNotFound();
		http.get().uri("/api/rankings/standard?period=month&at=2026-13").exchange().expectStatus().isBadRequest();
		http.get().uri("/api/rankings/standard?period=season&at=2026-fall").exchange().expectStatus().isBadRequest();
		http.get().uri("/api/rankings/standard?period=week").exchange().expectStatus().isBadRequest();
		http.get().uri("/api/rankings/standard/periods?kind=month").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.page").isEqualTo(0)
			.jsonPath("$.periods").isArray();
		http.get().uri("/api/rankings/standard/periods?kind=week").exchange().expectStatus().isBadRequest();
	}

	@Test
	void aClientIsAuthorizedThroughTheBrowserAndGetsItsTokenOnce() {
		WebTestClient client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(WAIT).build();
		Map<String, Object> started = client.post().uri("/api/client-authorizations")
			.bodyValue(Map.of("name", "peter-9950x", "software", "bestnode-client 0.1")).exchange().expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		String deviceCode = (String) started.get("deviceCode");
		String userCode = (String) started.get("userCode");
		assertThat(userCode).matches("[A-Z]{4}-[A-Z]{4}");
		assertThat(started.get("verificationUriComplete")).isEqualTo("http://localhost:8080/connect?code=" + userCode);
		assertThat(started.get("interval")).isEqualTo(5);
		assertThat(started.get("expiresIn")).isEqualTo(900);

		poll(client, deviceCode).expectStatus().isBadRequest().expectBody().jsonPath("$.error").isEqualTo("authorization_pending");
		poll(client, deviceCode).expectBody().jsonPath("$.error").isEqualTo("slow_down");

		TestAccounts.user(database, "approver");
		TestAccounts.client(database, "approver", "peter-9950x", "an-older-token-of-the-same-name");
		WebTestClient browser = TestAccounts.http(port, database, "approver");
		guest().get().uri("/api/client-authorizations/{code}", userCode).exchange().expectStatus().isUnauthorized();
		browser.get().uri("/api/client-authorizations/{code}", userCode.toLowerCase().replace("-", "")).exchange()
			.expectStatus().isOk().expectBody()
			.jsonPath("$.name").isEqualTo("peter-9950x-2")
			.jsonPath("$.software").isEqualTo("bestnode-client 0.1");
		browser.post().uri("/api/client-authorizations/{code}/approve", userCode).bodyValue(Map.of("name", "peter-9950x"))
			.exchange().expectStatus().isEqualTo(409);
		browser.post().uri("/api/client-authorizations/{code}/approve", userCode).bodyValue(Map.of("name", "peter-9950x-2"))
			.exchange().expectStatus().isNoContent();

		forgetLastPoll();
		Map<String, Object> token = poll(client, deviceCode).expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
		assertThat(token.get("name")).isEqualTo("approver/peter-9950x-2");
		forgetLastPoll();
		poll(client, deviceCode).expectStatus().isBadRequest().expectBody().jsonPath("$.error").isEqualTo("invalid_grant");

		try (var connected = TestClient.connect(socket())) {
			connected.send(new Hello(Version.current(), "test", null, (String) token.get("token")));
			assertThat(connected.next(Hello.class, WAIT).name()).isEqualTo("approver/peter-9950x-2");
		}
	}

	@Test
	void guessingUserCodesIsCutOff() {
		TestAccounts.user(database, "guesser");
		WebTestClient browser = TestAccounts.http(port, database, "guesser");
		for (int i = 0; i < 10; i++) {
			browser.get().uri("/api/client-authorizations/{code}", "ZZZZ-ZZZ" + (char) ('B' + i)).exchange()
				.expectStatus().isNotFound();
		}
		browser.get().uri("/api/client-authorizations/{code}", "ZZZZ-ZZZZ").exchange().expectStatus().isEqualTo(429);
		browser.post().uri("/api/client-authorizations/{code}/approve", "ZZZZ-ZZZZ").bodyValue(Map.of("name", "x"))
			.exchange().expectStatus().isEqualTo(429);
	}

	@Test
	void aDeniedOrExpiredAuthorizationTellsTheClient() {
		WebTestClient client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).responseTimeout(WAIT).build();
		TestAccounts.user(database, "denier");
		WebTestClient browser = TestAccounts.http(port, database, "denier");

		Map<String, Object> denied = start(client);
		browser.post().uri("/api/client-authorizations/{code}/deny", denied.get("userCode")).exchange()
			.expectStatus().isNoContent();
		poll(client, (String) denied.get("deviceCode")).expectBody().jsonPath("$.error").isEqualTo("access_denied");

		Map<String, Object> expired = start(client);
		database.sql("update client_authorization set expires_at = :past where user_code = :code")
			.bind("past", Instant.now().minusSeconds(1)).bind("code", expired.get("userCode")).then().block(WAIT);
		poll(client, (String) expired.get("deviceCode")).expectBody().jsonPath("$.error").isEqualTo("expired_token");
		browser.post().uri("/api/client-authorizations/{code}/approve", expired.get("userCode"))
			.bodyValue(Map.of("name", "late")).exchange().expectStatus().isNotFound();
	}

	/** A new token for the user's client laptop, since the test's earlier ones were replaced. */
	private static String current(WebTestClient http) {
		return (String) http.post().uri("/api/account/clients/laptop/token").exchange().expectStatus().isOk()
			.expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody().get("token");
	}

	private Map<String, Object> start(WebTestClient client) {
		return client.post().uri("/api/client-authorizations").bodyValue(Map.of("name", "box")).exchange()
			.expectStatus().isOk().expectBody(new ParameterizedTypeReference<Map<String, Object>>() {
			}).returnResult().getResponseBody();
	}

	private static WebTestClient.ResponseSpec poll(WebTestClient client, String deviceCode) {
		return client.post().uri("/api/client-authorizations/token").bodyValue(Map.of("deviceCode", deviceCode)).exchange();
	}

	/** The client waited its interval. */
	private void forgetLastPoll() {
		database.sql("update client_authorization set last_poll_at = null").then().block(WAIT);
	}

	private void setPassword(String username, String password) {
		String hash = "{argon2@v1}" + new Argon2PasswordEncoder(16, 32, 1, 19456, 2).encode(password);
		database.sql("update app_user set password_hash = :hash where username = :name").bind("hash", hash)
			.bind("name", username).then().block(WAIT);
	}

	private WebTestClient.ResponseSpec register(String username, String email, String password) {
		return guest().post().uri("/api/account/registration")
			.bodyValue(Map.of("username", username, "email", email, "password", password)).exchange();
	}

	private WebTestClient.ResponseSpec signIn(String login, String password) {
		return guest().post().uri("/api/session").bodyValue(Map.of("login", login, "password", password)).exchange();
	}

	private WebTestClient.ResponseSpec signInFrom(String visitor, String login) {
		return guest().post().uri("/api/session").header("X-Forwarded-For", visitor)
			.bodyValue(Map.of("login", login, "password", "Wrong-Password-1")).exchange();
	}

	private WebTestClient guest() {
		return TestAccounts.http(port, database, null);
	}

	private WebTestClient withSession(String session) {
		return guest().mutate().defaultCookie("BESTNODE_SESSION", session).build();
	}

	private URI socket() {
		return URI.create("ws://localhost:" + port + "/ws/client");
	}

	/** The token of the last mail to the address with such a link, from the log (log-only mail). */
	private static String mailed(CapturedOutput output, Pattern link, String to) {
		String last = null;
		for (String mail : output.getAll().split("Mail to ")) {
			if (mail.startsWith(to + " ")) {
				Matcher matcher = link.matcher(mail);
				if (matcher.find()) {
					last = matcher.group(1);
				}
			}
		}
		assertThat(last).as("a mail to " + to).isNotNull();
		return last;
	}

	private static int mails(CapturedOutput output, String to) {
		return output.getAll().split("Mail to " + Pattern.quote(to) + " ", -1).length - 1;
	}
}
