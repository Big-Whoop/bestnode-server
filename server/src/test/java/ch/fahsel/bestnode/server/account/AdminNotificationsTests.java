package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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

/** The admin notification address on the site settings and the mail about a confirmed registration (F50). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org" })
@ExtendWith(OutputCaptureExtension.class)
class AdminNotificationsTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	private static final String PASSWORD = AccountApiTests.PASSWORD;

	private static final String ADMINS = "ops@example.org";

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
		database.sql("delete from site_setting where key like 'admin-notifications%'").then().block(WAIT);
		saveSettings(Map.of("registrationOpen", true)).expectStatus().isOk();
	}

	@Test
	void anAdminSetsChangesAndClearsTheAddress() {
		root().get().uri("/api/site-settings").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.adminNotificationAddress").doesNotExist()
			.jsonPath("$.mailWorks").isEqualTo(true);

		saveSettings(Map.of("adminNotificationAddress", " Ops@Example.org ")).expectStatus().isOk().expectBody()
			.jsonPath("$.adminNotificationAddress").isEqualTo(ADMINS)
			.jsonPath("$.registrationOpen").isEqualTo(true);
		root().get().uri("/api/site-settings").exchange().expectBody()
			.jsonPath("$.adminNotificationAddress").isEqualTo(ADMINS);

		// another switch leaves the address as it is
		saveSettings(Map.of("usersMayCreateSeries", false)).expectStatus().isOk().expectBody()
			.jsonPath("$.adminNotificationAddress").isEqualTo(ADMINS);

		saveSettings(Map.of("adminNotificationAddress", "not an address")).expectStatus().isBadRequest().expectBody()
			.jsonPath("$.field").isEqualTo("adminNotificationAddress");
		root().get().uri("/api/site-settings").exchange().expectBody()
			.jsonPath("$.adminNotificationAddress").isEqualTo(ADMINS);

		saveSettings(Map.of("adminNotificationAddress", "")).expectStatus().isOk().expectBody()
			.jsonPath("$.adminNotificationAddress").doesNotExist();
	}

	@Test
	void onlyAdminsSeeAndChangeTheAddress() {
		saveSettings(Map.of("adminNotificationAddress", ADMINS)).expectStatus().isOk();
		WebTestClient someone = TestAccounts.http(port, database, "someone");
		someone.get().uri("/api/site-settings").exchange().expectStatus().isForbidden();
		someone.put().uri("/api/site-settings").bodyValue(Map.of("adminNotificationAddress", "me@example.org")).exchange()
			.expectStatus().isForbidden();
		someone.post().uri("/api/site-settings/test-notification").exchange().expectStatus().isForbidden();
		guest().post().uri("/api/site-settings/test-notification").exchange().expectStatus().isUnauthorized();
		String site = new String(guest().get().uri("/api/site").exchange().expectStatus().isOk().expectBody()
			.returnResult().getResponseBody());
		assertThat(site).doesNotContain(ADMINS);
	}

	@Test
	void theTestMailGoesToTheStoredAddress(CapturedOutput output) {
		root().post().uri("/api/site-settings/test-notification").exchange().expectStatus().isEqualTo(409);
		saveSettings(Map.of("adminNotificationAddress", ADMINS)).expectStatus().isOk();
		int before = mails(output, ADMINS, "test notification");
		root().post().uri("/api/site-settings/test-notification").exchange().expectStatus().isNoContent();
		assertThat(mails(output, ADMINS, "test notification")).isEqualTo(before + 1);
	}

	@Test
	void aConfirmedRegistrationIsMailedOnce(CapturedOutput output) {
		saveSettings(Map.of("adminNotificationAddress", ADMINS)).expectStatus().isOk();
		register("newbie", "newbie@example.org").expectStatus().isAccepted();
		String token = mailed(output, CONFIRM, "newbie@example.org");
		assertThat(notifications(output, "newbie")).as("not before the confirmation").isZero();

		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", token)).exchange()
			.expectStatus().isOk().expectBody().jsonPath("$.username").isEqualTo("newbie");
		String mail = awaitNotification(output, "newbie");
		UUID id = TestAccounts.user(database, "newbie");
		assertThat(mail).contains("Username: newbie", "E-mail: newbie@example.org", "Registered: ", "Confirmed: ",
				"http://localhost:8080/admin/users/" + id);

		// a reset of the confirmed account notifies nobody
		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "newbie@example.org")).exchange()
			.expectStatus().isAccepted();
		guest().put().uri("/api/account/password-reset")
			.bodyValue(Map.of("token", mailed(output, RESET, "newbie@example.org"), "password", "Another-Pass-42"))
			.exchange().expectStatus().isOk();
		// a known address registers nothing
		register("again", "newbie@example.org").expectStatus().isAccepted();
		// another confirmation, mailed after these, shows that the stream has passed them
		register("marker", "marker@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", mailed(output, CONFIRM, "marker@example.org")))
			.exchange().expectStatus().isOk();
		awaitNotification(output, "marker");
		assertThat(notifications(output, "newbie")).isEqualTo(1);
		assertThat(notifications(output, "again")).isZero();
	}

	@Test
	void aResetThatConfirmsAnAccountNotifiesOnce(CapturedOutput output) {
		saveSettings(Map.of("adminNotificationAddress", ADMINS)).expectStatus().isOk();
		register("resetter", "resetter@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "resetter@example.org")).exchange()
			.expectStatus().isAccepted();
		guest().put().uri("/api/account/password-reset")
			.bodyValue(Map.of("token", mailed(output, RESET, "resetter@example.org"), "password", "Brand-New-Pass-42"))
			.exchange().expectStatus().isOk();
		awaitNotification(output, "resetter");
		// a second reset finds the account confirmed and notifies nobody
		guest().post().uri("/api/account/password-reset").bodyValue(Map.of("email", "resetter@example.org")).exchange()
			.expectStatus().isAccepted();
		guest().put().uri("/api/account/password-reset")
			.bodyValue(Map.of("token", mailed(output, RESET, "resetter@example.org"), "password", "Brand-New-Pass-43"))
			.exchange().expectStatus().isOk();
		register("marker2", "marker2@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", mailed(output, CONFIRM, "marker2@example.org")))
			.exchange().expectStatus().isOk();
		awaitNotification(output, "marker2");
		assertThat(notifications(output, "resetter")).isEqualTo(1);
	}

	@Test
	void withoutAnAddressNothingIsSent(CapturedOutput output) {
		register("quiet", "quiet@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", mailed(output, CONFIRM, "quiet@example.org")))
			.exchange().expectStatus().isOk();
		// a later notification with an address shows that the stream has passed the first confirmation
		saveSettings(Map.of("adminNotificationAddress", ADMINS)).expectStatus().isOk();
		register("loud", "loud@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/confirmation").bodyValue(Map.of("token", mailed(output, CONFIRM, "loud@example.org")))
			.exchange().expectStatus().isOk();
		awaitNotification(output, "loud");
		assertThat(notifications(output, "quiet")).isZero();
	}

	@Test
	void theMailsAreInTheLanguageOfTheAdminWhoSetTheAddress(CapturedOutput output) {
		root().put().uri("/api/site-settings").header("Accept-Language", "de-CH")
			.bodyValue(Map.of("adminNotificationAddress", ADMINS)).exchange().expectStatus().isOk();
		root().post().uri("/api/site-settings/test-notification").header("Accept-Language", "de-CH").exchange()
			.expectStatus().isNoContent();
		assertThat(mails(output, ADMINS, "Testbenachrichtigung")).isEqualTo(1);

		// the notifications go out later, in the language stored with the address
		register("deutsch", "deutsch@example.org").expectStatus().isAccepted();
		guest().post().uri("/api/account/confirmation")
			.bodyValue(Map.of("token", mailed(output, CONFIRM, "deutsch@example.org"))).exchange()
			.expectStatus().isOk();
		Instant until = Instant.now().plus(WAIT);
		while (mails(output, ADMINS, "Neue Registrierung: deutsch\n") == 0) {
			assertThat(Instant.now()).as("the German notification").isBefore(until);
			pause();
		}
		assertThat(mails(output, ADMINS, "Benutzername: deutsch")).isEqualTo(1);
	}

	// Helpers

	private WebTestClient.ResponseSpec saveSettings(Map<String, Object> settings) {
		return root().put().uri("/api/site-settings").bodyValue(new HashMap<>(settings)).exchange();
	}

	private WebTestClient.ResponseSpec register(String username, String email) {
		return guest().post().uri("/api/account/registration")
			.bodyValue(Map.of("username", username, "email", email, "password", PASSWORD)).exchange();
	}

	private WebTestClient root() {
		return TestAccounts.http(port, database, "root");
	}

	private WebTestClient guest() {
		return TestAccounts.http(port, database, null);
	}

	/** The notification about the user, once the stream has sent it. */
	private static String awaitNotification(CapturedOutput output, String username) {
		Instant until = Instant.now().plus(WAIT);
		while (Instant.now().isBefore(until)) {
			for (String mail : output.getAll().split("Mail to ")) {
				if (mail.startsWith(ADMINS + " ") && mail.contains("new registration: " + username + "\n")) {
					return mail;
				}
			}
			pause();
		}
		throw new AssertionError("no notification about " + username);
	}

	private static void pause() {
		try {
			Thread.sleep(50);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new AssertionError(interrupted);
		}
	}

	private static int notifications(CapturedOutput output, String username) {
		return mails(output, ADMINS, "new registration: " + username + "\n");
	}

	private static int mails(CapturedOutput output, String to, String subject) {
		int count = 0;
		for (String mail : output.getAll().split("Mail to ")) {
			if (mail.startsWith(to + " ") && mail.contains(subject)) {
				count++;
			}
		}
		return count;
	}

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
}
