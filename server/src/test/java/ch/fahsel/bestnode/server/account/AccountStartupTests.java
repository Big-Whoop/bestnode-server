package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.game.SiteProperties;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.RecordedExit;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The start-up of accounts: yolo mode refused with users, the daily clean-up (F05). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ExtendWith(OutputCaptureExtension.class)
class AccountStartupTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@Autowired
	private DatabaseClient database;

	@Autowired
	private AccountStore store;

	@Autowired
	private Passwords passwords;

	@Autowired
	private SiteProperties site;

	@Autowired
	private ClientAccounts clients;

	@Autowired
	private RecordedExit exit;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void yoloModeOnADatabaseWithUsersStopsTheServer(CapturedOutput output) {
		TestAccounts.user(database, "existing");
		var yolo = new AccountStartup(store, passwords, clients, properties(true), exit, site);

		yolo.work().blockLast(WAIT);

		assertThat(exit.codes()).containsExactly(1);
		assertThat(output.getAll()).contains("a server with users does not start in yolo mode");
	}

	@Test
	void deletesUnconfirmedAccountsAfterSevenDays() {
		UUID old = UUID.randomUUID();
		database.sql("""
				insert into app_user (id, username, email, password_hash, created_at)
				values (:id, 'stale', 'stale@example.org', '{argon2@v1}x', :at)
				""").bind("id", old).bind("at", Instant.now().minus(Duration.ofDays(8))).then().block(WAIT);
		database.sql("""
				insert into app_user (id, username, email, password_hash, created_at)
				values (:id, 'fresh', 'fresh@example.org', '{argon2@v1}x', :at)
				""").bind("id", UUID.randomUUID()).bind("at", Instant.now().minus(Duration.ofDays(6))).then().block(WAIT);

		new AccountStartup(store, passwords, clients, properties(false), exit, site).work().take(1).blockLast(WAIT);

		assertThat(store.userByUsername("stale").blockOptional(WAIT)).isEmpty();
		assertThat(store.userByUsername("fresh").blockOptional(WAIT)).isPresent();
	}

	static AccountProperties properties(boolean yolo) {
		return new AccountProperties(yolo, List.of(), null, 20, false, new AccountProperties.Argon2(16, 32, 19456, 2, 1));
	}
}
