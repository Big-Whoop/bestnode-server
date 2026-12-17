package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** With {@code bestnode.access.guest-spectating: false} a guest sees only the sign-in page (F05). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "bestnode.access.guest-spectating=false")
class GuestSpectatingTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
	}

	@Test
	void aGuestSeesNothingButTheSiteAndTheSignIn() {
		var guest = TestAccounts.http(port, database, null);
		guest.get().uri("/api/tournaments").exchange().expectStatus().isUnauthorized();
		guest.get().uri("/api/games").exchange().expectStatus().isUnauthorized();
		guest.get().uri("/api/online").exchange().expectStatus().isUnauthorized();
		guest.get().uri("/api/online/events").exchange().expectStatus().isUnauthorized();
		guest.get().uri("/api/site").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.guestSpectating").isEqualTo(false);
		guest.get().uri("/").exchange().expectStatus().value(status -> org.assertj.core.api.Assertions.assertThat(status)
			.isNotEqualTo(401));

		// F47: the operator's pages and the contact form stay reachable
		guest.get().uri("/api/pages").exchange().expectStatus().isOk();
		guest.get().uri("/api/contact").exchange().expectStatus().isOk();
		guest.get().uri("/api/pages/missing").exchange().expectStatus().isNotFound();

		var user = TestAccounts.http(port, database, "watcher");
		user.get().uri("/api/tournaments").exchange().expectStatus().isOk();
		user.get().uri("/api/games").exchange().expectStatus().isOk();
		user.get().uri("/api/online").exchange().expectStatus().isOk();
	}
}
