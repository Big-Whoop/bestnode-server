package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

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

/** The start-up of accounts: yolo mode refused with users, the bootstrap account, the daily clean-up (F05). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
		properties = { "bestnode.account.bootstrap.username=first", "bestnode.account.bootstrap.email=First@Example.org" })
@ExtendWith(OutputCaptureExtension.class)
class AccountStartupTests {

	private static final Duration WAIT = Duration.ofSeconds(10);

	@Autowired
	private DatabaseClient database;

	@Autowired
	private AccountStore store;

	@Autowired
	private AccountService accounts;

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
		var yolo = new AccountStartup(store, accounts, clients, properties(true, null), exit);

		yolo.work().blockLast(WAIT);

		assertThat(exit.codes()).containsExactly(1);
		assertThat(output.getAll()).contains("a server with users does not start in yolo mode");
	}

	@Test
	void createsTheBootstrapAccountOnceAndMailsItAResetLink() {
		new AccountStartup(store, accounts, clients,
				properties(false, new AccountProperties.Bootstrap("first", "First@Example.org")), exit).work()
			.take(1)
			.blockLast(WAIT);

		AccountStore.StoredUser first = store.userByUsername("first").block(WAIT);
		assertThat(first.email()).isEqualTo("first@example.org");
		assertThat(first.passwordHash()).isNull();
		Long resets = database.sql("select count(*) as n from user_token where purpose = 'reset' and user_id = :id")
			.bind("id", first.id())
			.map(row -> row.get("n", Long.class))
			.one()
			.block(WAIT);
		assertThat(resets).isEqualTo(1);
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

		new AccountStartup(store, accounts, clients, properties(false, null), exit).work().take(1).blockLast(WAIT);

		assertThat(store.userByUsername("stale").blockOptional(WAIT)).isEmpty();
		assertThat(store.userByUsername("fresh").blockOptional(WAIT)).isPresent();
	}

	private static AccountProperties properties(boolean yolo, AccountProperties.Bootstrap bootstrap) {
		return new AccountProperties(yolo, List.of(), bootstrap, 20, false, new AccountProperties.Argon2(16, 32, 19456, 2, 1));
	}
}
