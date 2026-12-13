package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import ch.fahsel.bestnode.server.support.TestAccounts;
import ch.fahsel.bestnode.server.tablebase.TestTables;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A server with the test tables, complete up to 3 pieces, offers the tablebase rule up to 3 pieces (F16); the
 * server without tables refuses it ({@code TournamentApiTests}).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TablebaseApiTests {

	@LocalServerPort
	private int port;

	@Autowired
	private DatabaseClient database;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.registerAccounts(registry);
		registry.add("bestnode.tablebases.syzygy-paths", () -> TestTables.directory().toString());
	}

	@Test
	void theSiteNamesItsTablesAndTournamentsMayUseThem() {
		var guest = TestAccounts.http(port, database, null);
		guest.get().uri("/api/site").exchange().expectStatus().isOk().expectBody()
			.jsonPath("$.tablebasePieces").isEqualTo(3);

		var owner = TestAccounts.http(port, database, "owner");
		owner.post().uri("/api/tournaments").bodyValue(Map.of("name", "Endgames", "adjudication",
				Map.of("tablebase", Map.of("maxPieces", 3, "results", "draws", "ignore50", true)))).exchange()
			.expectStatus().isCreated().expectBody()
			.jsonPath("$.settings.adjudication.tablebase.maxPieces").isEqualTo(3)
			.jsonPath("$.settings.adjudication.tablebase.results").isEqualTo("draws")
			.jsonPath("$.settings.adjudication.tablebase.ignore50").isEqualTo(true);
		owner.post().uri("/api/tournaments").bodyValue(Map.of("name", "Bigger endgames", "adjudication",
				Map.of("tablebase", Map.of("maxPieces", 5)))).exchange()
			.expectStatus().isBadRequest().expectBody()
			.jsonPath("$.field").isEqualTo("adjudication.tablebase.maxPieces")
			.jsonPath("$.reason").isEqualTo("this server has tablebases up to 3 pieces");
	}
}
