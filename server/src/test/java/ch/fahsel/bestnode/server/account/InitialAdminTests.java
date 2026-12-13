package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.ApplicationExit;
import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.RecordedExit;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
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
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The initial admin with its password in the log and its setup at the first sign-in (F13). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ExtendWith(OutputCaptureExtension.class)
class InitialAdminTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	private static final Pattern PASSWORD = Pattern.compile("password: (\\S+)");

	private static final String BANNER = "BestNode initial admin";

	private static final String NEW_PASSWORD = "Quiet-River-Stone-42";

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private AccountStore store;

	@Autowired
	private Passwords passwords;

	@Autowired
	private ClientAccounts clients;

	@Autowired
	private SiteProperties site;

	@Autowired
	private RecordedExit exit;

	@Autowired
	private Throttle throttle;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry, "initial_admin");
	}

	private static boolean contextStarted;

	/** The banners in the output before the test, such as the one of the test server's own start. */
	private int bannersBefore;

	/**
	 * Every test starts on an empty database, as a new server does, once the start-up of the test's own server has
	 * created its initial admin.
	 */
	@BeforeEach
	void empty(CapturedOutput output) {
		throttle.clear();
		if (!contextStarted) {
			store.countUsers().filter(users -> users > 0).repeatWhenEmpty(50, ticks -> ticks.delayElements(
					Duration.ofMillis(100))).block(WAIT);
			contextStarted = true;
		}
		database.sql("delete from app_user").then().block(WAIT);
		bannersBefore = 0;
		bannersBefore = banners(output);
	}

	@Test
	void anEmptyDatabaseGetsTheInitialAdminWithItsPasswordOnlyInTheLog(CapturedOutput output) {
		String password = start(output);

		assertThat(banners(output)).isEqualTo(1);
		assertThat(output.getAll()).contains("sign in at http://localhost:8080/sign-in").contains("username: admin");
		Map<String, Object> admin = database.sql("select * from app_user").fetch().one().block(WAIT);
		assertThat(admin).containsEntry("username", "admin").containsEntry("email", null).containsEntry("admin", true)
			.containsEntry("must_set_up", true);
		assertThat(admin.get("confirmed_at")).isNotNull();
		assertThat((String) admin.get("password_hash")).startsWith("{argon2@v1}$argon2id$").doesNotContain(password);
		assertThat(password).hasSize(24).matches(".*[A-Z].*").matches(".*[a-z].*").matches(".*[0-9].*")
			.matches(".*[^A-Za-z0-9].*");
	}

	@Test
	void beforeItsSetupTheInitialAdminMaySetItselfUpOnly(CapturedOutput output) {
		WebTestClient admin = signedIn("admin", start(output));

		admin.get().uri("/api/account").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.username").isEqualTo("admin")
			.jsonPath("$.setupRequired").isEqualTo(true)
			.jsonPath("$.admin").isEqualTo(false);
		refusedForSetup(admin.post().uri("/api/tournaments").bodyValue(Map.of("name", "early")).exchange());
		refusedForSetup(admin.post().uri("/api/account/clients").bodyValue(Map.of("name", "box")).exchange());
		refusedForSetup(admin.get().uri("/api/site-settings").exchange());
		refusedForSetup(admin.get().uri("/api/account/clients").exchange());
		admin.get().uri("/api/games").exchange().expectStatus().isOk();
		admin.get().uri("/api/tournaments").exchange().expectStatus().isOk();
		admin.get().uri("/api/site").exchange().expectStatus().isOk();
	}

	@Test
	void theSetupEndsTheRestrictionAndMakesAnAdminWithoutConfiguration(CapturedOutput output) {
		String initial = start(output);
		WebTestClient admin = signedIn("admin", initial);

		admin.put().uri("/api/account/setup").bodyValue(setup("peter", "Peter@Example.org", NEW_PASSWORD)).exchange()
			.expectStatus().isOk().expectBody().jsonPath("$.username").isEqualTo("peter");

		admin.get().uri("/api/account").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.username").isEqualTo("peter")
			.jsonPath("$.email").isEqualTo("peter@example.org")
			.jsonPath("$.admin").isEqualTo(true)
			.jsonPath("$.setupRequired").isEqualTo(false);
		admin.put().uri("/api/site-settings").bodyValue(Map.of("registrationOpen", true)).exchange().expectStatus().isOk();
		signIn("peter", initial).expectStatus().isUnauthorized();
		signIn("peter@example.org", NEW_PASSWORD).expectStatus().isNoContent();
		assertThat(output.getAll()).contains("Mail to peter@example.org");
	}

	@Test
	void theSetupEndsTheAdminsOtherSessions(CapturedOutput output) {
		String initial = start(output);
		WebTestClient first = signedIn("admin", initial);
		WebTestClient second = signedIn("admin", initial);

		first.put().uri("/api/account/setup").bodyValue(setup("admin", "root@example.org", NEW_PASSWORD)).exchange()
			.expectStatus().isOk();

		second.get().uri("/api/account").exchange().expectStatus().isUnauthorized();
		first.get().uri("/api/account").exchange().expectStatus().isOk().expectBody().jsonPath("$.username")
			.isEqualTo("admin");
	}

	@Test
	void aSetupThatBreaksARuleIsRefused(CapturedOutput output) {
		String initial = start(output);
		TestAccounts.user(database, "taken");
		WebTestClient admin = signedIn("admin", initial);

		admin.put().uri("/api/account/setup").bodyValue(setup("admin", "root@example.org", initial)).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("password");
		admin.put().uri("/api/account/setup").bodyValue(setup("admin", "root@example.org", "weak")).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("password");
		admin.put().uri("/api/account/setup").bodyValue(setup("taken", "root@example.org", NEW_PASSWORD)).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.field").isEqualTo("username");
		admin.put().uri("/api/account/setup").bodyValue(setup("admin", "taken@example.org", NEW_PASSWORD)).exchange()
			.expectStatus().isEqualTo(409).expectBody().jsonPath("$.field").isEqualTo("email");
		admin.put().uri("/api/account/setup").bodyValue(setup("admin", "no-address", NEW_PASSWORD)).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("email");
		admin.put().uri("/api/account/setup").bodyValue(setup("x", "root@example.org", NEW_PASSWORD)).exchange()
			.expectStatus().isBadRequest().expectBody().jsonPath("$.field").isEqualTo("username");

		admin.get().uri("/api/account").exchange().expectBody().jsonPath("$.setupRequired").isEqualTo(true);
	}

	@Test
	void aRestartBeforeTheSetupGivesANewPasswordAndAfterItNothing(CapturedOutput output) {
		String first = start(output);
		WebTestClient before = signedIn("admin", first);

		String second = start(output);
		assertThat(second).isNotEqualTo(first);
		assertThat(banners(output)).isEqualTo(2);
		signIn("admin", first).expectStatus().isUnauthorized();
		before.get().uri("/api/account").exchange().expectStatus().isUnauthorized();

		signedIn("admin", second).put().uri("/api/account/setup")
			.bodyValue(setup("admin", "root@example.org", NEW_PASSWORD)).exchange().expectStatus().isOk();
		startup().work().take(1).blockLast(WAIT);

		assertThat(banners(output)).isEqualTo(2);
		assertThat(store.countUsers().block(WAIT)).isEqualTo(1);
		signIn("admin", NEW_PASSWORD).expectStatus().isNoContent();
	}

	@Test
	void theAdminResetsItsPasswordByMailAfterTheSetup(CapturedOutput output) {
		signedIn("admin", start(output)).put().uri("/api/account/setup")
			.bodyValue(setup("admin", "root@example.org", NEW_PASSWORD)).exchange().expectStatus().isOk();

		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "root@example.org")).exchange()
			.expectStatus().isAccepted();

		Matcher reset = Pattern.compile("Mail to root@example.org .*?/reset#token=([A-Za-z0-9_-]+)", Pattern.DOTALL)
			.matcher(output.getAll());
		assertThat(reset.find()).isTrue();
		guest().put().uri("/api/account/password-reset")
			.bodyValue(Map.of("token", reset.group(1), "password", "Second-River-Stone-43")).exchange()
			.expectStatus().is2xxSuccessful();
		signIn("admin", "Second-River-Stone-43").expectStatus().isNoContent();
	}

	@Test
	void aDatabaseWithUsersGetsNoInitialAdmin(CapturedOutput output) {
		TestAccounts.user(database, "someone");

		startup().work().take(1).blockLast(WAIT);

		assertThat(banners(output)).isZero();
		assertThat(store.userByUsername("admin").blockOptional(WAIT)).isEmpty();
	}

	@Test
	void yoloModeOnAnEmptyDatabaseCreatesNoAdmin(CapturedOutput output) {
		new AccountStartup(store, passwords, clients, AccountStartupTests.properties(true), (ApplicationExit) exit, site)
			.work()
			.blockLast(WAIT);

		assertThat(banners(output)).isZero();
		assertThat(store.countUsers().block(WAIT)).isZero();
	}

	@Test
	void theBootstrapSettingIsGone() {
		assertThatThrownBy(() -> new AccountProperties(false, List.of(), Map.of("username", "peter"), 20, false,
				new AccountProperties.Argon2(16, 32, 19456, 2, 1)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("bestnode.account.bootstrap is gone")
			.hasMessageContaining("initial password to the log");
	}

	/** The server's start-up on the database as it is; the initial password it logged. */
	private String start(CapturedOutput output) {
		int before = banners(output);
		startup().work().take(1).blockLast(WAIT);
		assertThat(banners(output)).as("one more banner").isEqualTo(before + 1);
		Matcher matcher = PASSWORD.matcher(output.getAll());
		String last = null;
		while (matcher.find()) {
			last = matcher.group(1);
		}
		return last;
	}

	private AccountStartup startup() {
		return new AccountStartup(store, passwords, clients, AccountStartupTests.properties(false), exit, site);
	}

	/** The banners logged during the test. */
	private int banners(CapturedOutput output) {
		return output.getAll().split(Pattern.quote(BANNER), -1).length - 1 - bannersBefore;
	}

	private static void refusedForSetup(WebTestClient.ResponseSpec response) {
		response.expectStatus().isForbidden().expectBody().jsonPath("$.field").isEqualTo("setup");
	}

	private static Map<String, String> setup(String username, String email, String password) {
		return Map.of("username", username, "email", email, "password", password);
	}

	/** A client for the HTTP API with the session of a sign-in. */
	private WebTestClient signedIn(String login, String password) {
		String session = signIn(login, password).expectStatus().isNoContent().expectBody().returnResult()
			.getResponseCookies().getFirst("BESTNODE_SESSION").getValue();
		return guest().mutate().defaultCookie("BESTNODE_SESSION", session).build();
	}

	private WebTestClient.ResponseSpec signIn(String login, String password) {
		return guest().post().uri("/api/session").bodyValue(Map.of("login", login, "password", password)).exchange();
	}

	private WebTestClient guest() {
		return TestAccounts.http(port, database, null);
	}
}
