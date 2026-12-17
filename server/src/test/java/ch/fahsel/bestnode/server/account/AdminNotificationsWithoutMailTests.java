package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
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

/** A notification that cannot be sent does not stop the confirmation (F50). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = { "bestnode.account.admins=root@example.org", "bestnode.mail.log-only=false" })
@ExtendWith(OutputCaptureExtension.class)
class AdminNotificationsWithoutMailTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@Autowired
	private AccountStore store;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void aFailedNotificationLeavesTheConfirmationAsItIs(CapturedOutput output) {
		TestAccounts.user(database, "root");
		database.sql("update app_user set email = 'root@example.org' where username = 'root'").then().block(WAIT);
		WebTestClient root = TestAccounts.http(port, database, "root");
		root.put().uri("/api/site-settings").bodyValue(Map.of("adminNotificationAddress", "ops@example.org")).exchange()
			.expectStatus().isOk().expectBody()
			.jsonPath("$.mailWorks").isEqualTo(false)
			.jsonPath("$.adminNotificationAddress").isEqualTo("ops@example.org");
		root.post().uri("/api/site-settings/test-notification").exchange().expectStatus().isEqualTo(503);

		// registered without its mail, which this server cannot send
		UUID id = UUID.randomUUID();
		Instant now = Instant.now();
		String token = Secrets.random();
		store.createUser(new AccountStore.StoredUser(id, "unmailed", "unmailed@example.org", null, null, false, now))
			.then(store.createToken(id, "confirm", Secrets.hash(token), now.plus(Duration.ofHours(1))))
			.block(WAIT);

		TestAccounts.http(port, database, null).post().uri("/api/account/confirmation").bodyValue(Map.of("token", token))
			.exchange().expectStatus().isOk().expectBody().jsonPath("$.username").isEqualTo("unmailed");
		Instant until = Instant.now().plus(WAIT);
		while (!output.getAll().lines().anyMatch(line -> line.contains("WARN")
				&& line.contains("An admin notification (new registration: unmailed) could not be sent"))) {
			assertThat(Instant.now()).as("the failure in the log").isBefore(until);
			pause();
		}
		assertThat(database.sql("select confirmed_at from app_user where id = :id").bind("id", id)
			.map(row -> row.get("confirmed_at", Instant.class)).one().block(WAIT)).isNotNull();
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
}
