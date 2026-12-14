package ch.fahsel.bestnode.server.tablebase;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The tables' card over the HTTP API (F32): only admins see and use it, and a server without a download folder says
 * that downloads are off and refuses a target, while it still tells what the levels are.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "bestnode.account.admins=keeper@example.org")
class TablebaseDownloadApiTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry, "tablebases");
	}

	@Test
	void onlyAdminsSeeAndUseTheCard() {
		var guest = TestAccounts.http(port, database, null);
		guest.get().uri("/api/site/tablebases").exchange().expectStatus().isUnauthorized();
		guest.put().uri("/api/site/tablebases").bodyValue(Map.of("target", 5)).exchange().expectStatus().isUnauthorized();

		var user = TestAccounts.http(port, database, "visitor");
		user.get().uri("/api/site/tablebases").exchange().expectStatus().isForbidden();
		user.put().uri("/api/site/tablebases").bodyValue(Map.of("target", 5)).exchange().expectStatus().isForbidden();
		user.put().uri("/api/site/tablebases").bodyValue(Map.of("target", 7)).exchange().expectStatus().isForbidden();
		for (String action : new String[] { "pause", "resume", "check" }) {
			user.post().uri("/api/site/tablebases/" + action).exchange().expectStatus().isForbidden();
		}
	}

	@Test
	void withoutAFolderTheCardSaysThatDownloadsAreOffAndATargetIsRefused() {
		var admin = TestAccounts.http(port, database, "keeper");

		admin.get().uri("/api/site/tablebases").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.available").isEqualTo(0)
			.jsonPath("$.writable").isEqualTo(false)
			.jsonPath("$.off").isEqualTo("no download folder is configured")
			.jsonPath("$.target").isEqualTo(0)
			.jsonPath("$.state").isEqualTo("idle")
			.jsonPath("$.levels[0].level").isEqualTo(5)
			.jsonPath("$.levels[0].files").isEqualTo(145)
			.jsonPath("$.levels[0].bytes").isEqualTo(396105616)
			.jsonPath("$.levels[1].level").isEqualTo(6)
			.jsonPath("$.levels[1].files").isEqualTo(365)
			.jsonPath("$.levels[1].present").isEqualTo(0);

		admin.put().uri("/api/site/tablebases").bodyValue(Map.of("target", 5)).exchange()
			.expectStatus().isEqualTo(409).expectBody()
			.jsonPath("$.reason").isEqualTo("downloads are off: no download folder is configured");
		admin.put().uri("/api/site/tablebases").bodyValue(Map.of("target", 7)).exchange()
			.expectStatus().isBadRequest().expectBody()
			.jsonPath("$.reason").isEqualTo("the target is 0, 5 or 6 pieces");
		admin.post().uri("/api/site/tablebases/pause").exchange().expectStatus().isEqualTo(409);
		admin.get().uri("/api/site").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.tablebasePieces").isEqualTo(0);
	}
}
