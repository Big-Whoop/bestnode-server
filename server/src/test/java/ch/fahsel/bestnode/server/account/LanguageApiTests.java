package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.i18n.Messages;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.util.HashMap;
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
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

/** The account's language and the language of the server's refusals and mails (F48). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org" })
@ExtendWith(OutputCaptureExtension.class)
class LanguageApiTests {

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
		EmbeddedDatabase.registerAccounts(registry);
	}

	@BeforeEach
	void open() {
		throttle.clear();
		TestAccounts.user(database, "root");
		database.sql("update app_user set email = 'root@example.org' where username = 'root'").then().block(WAIT);
		TestAccounts.http(port, database, "root").put().uri("/api/site-settings")
			.bodyValue(Map.of("registrationOpen", true)).exchange().expectStatus().isOk();
	}

	@Test
	void theAccountKeepsALanguageThereIsAFileFor() {
		TestAccounts.user(database, "lena");
		WebTestClient lena = TestAccounts.http(port, database, "lena");

		lena.get().uri("/api/account").exchange().expectBody().jsonPath("$.language").isEmpty();
		lena.put().uri("/api/account/language").bodyValue(Map.of("language", "de")).exchange().expectStatus().isNoContent();
		lena.get().uri("/api/account").exchange().expectBody().jsonPath("$.language").isEqualTo("de");
		lena.put().uri("/api/account/language").bodyValue(Map.of("language", "xx")).exchange().expectStatus()
			.isBadRequest().expectBody().jsonPath("$.field").isEqualTo("language");
		var automatic = new HashMap<String, Object>();
		automatic.put("language", null);
		lena.put().uri("/api/account/language").bodyValue(automatic).exchange().expectStatus().isNoContent();
		lena.get().uri("/api/account").exchange().expectBody().jsonPath("$.language").isEmpty();
		TestAccounts.http(port, database, null).put().uri("/api/account/language").bodyValue(Map.of("language", "de"))
			.exchange().expectStatus().isUnauthorized();
	}

	@Test
	void aRefusalIsInTheRequestsLanguage() {
		TestAccounts.user(database, "taken");
		String german = Messages.BUNDLED.text("de", "server.account.thisUsernameTaken", Map.of());
		String english = Messages.BUNDLED.text("en", "server.account.thisUsernameTaken", Map.of());
		assertThat(german).isNotEqualTo(english);

		register("taken", "new@example.org", "de-CH,de;q=0.9,en;q=0.5").expectStatus().isEqualTo(409).expectBody()
			.jsonPath("$.reason").isEqualTo(german).jsonPath("$.field").isEqualTo("username").jsonPath("$.text").doesNotExist();
		register("taken", "new@example.org", "en").expectStatus().isEqualTo(409).expectBody()
			.jsonPath("$.reason").isEqualTo(english);
		register("taken", "new@example.org", "fr-CH").expectStatus().isEqualTo(409).expectBody()
			.jsonPath("$.reason").isEqualTo(english);
	}

	@Test
	void mailsGoInTheLanguageOfTheRequestTheSettingOrTheLastSignIn(CapturedOutput output) {
		register("heidi", "heidi@example.org", "de-CH").expectStatus().isAccepted();
		assertThat(output.getAll()).contains("Mail to heidi@example.org (log-only): BestNode: "
				+ Messages.BUNDLED.text("de", "mail.confirm.subject", Map.of()));

		TestAccounts.user(database, "ernst");
		setPassword("ernst");
		database.sql("update app_user set language = 'en' where username = 'ernst'").then().block(WAIT);
		TestAccounts.http(port, database, null).post().uri("/api/account/password-reset").header("Accept-Language", "de")
			.bodyValue(Map.of("email", "ernst@example.org")).exchange().expectStatus().isAccepted();
		assertThat(output.getAll()).contains("Mail to ernst@example.org (log-only): BestNode: "
				+ Messages.BUNDLED.text("en", "mail.reset.subject", Map.of()));

		UUID kurt = TestAccounts.user(database, "kurt");
		setPassword("kurt");
		TestAccounts.http(port, database, null).post().uri("/api/session").header("Accept-Language", "de-CH")
			.bodyValue(Map.of("login", "kurt", "password", PASSWORD)).exchange().expectStatus().isNoContent();
		TestAccounts.http(port, database, "root").post().uri("/api/admin/users/" + kurt + "/block").bodyValue(Map.of())
			.exchange().expectStatus().isOk();
		assertThat(output.getAll()).contains("Mail to kurt@example.org (log-only): BestNode: "
				+ Messages.BUNDLED.text("de", "mail.blocked.subject", Map.of()));
	}

	private WebTestClient.ResponseSpec register(String username, String email, String languages) {
		return TestAccounts.http(port, database, null).post().uri("/api/account/registration")
			.header("Accept-Language", languages)
			.bodyValue(Map.of("username", username, "email", email, "password", PASSWORD)).exchange();
	}

	private void setPassword(String username) {
		String hash = "{argon2@v1}" + new Argon2PasswordEncoder(16, 32, 1, 19456, 2).encode(PASSWORD);
		database.sql("update app_user set password_hash = :hash where username = :name").bind("hash", hash)
			.bind("name", username).then().block(WAIT);
	}
}
