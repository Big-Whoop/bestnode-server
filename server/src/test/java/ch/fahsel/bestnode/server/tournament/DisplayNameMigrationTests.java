package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/** {@code V15}: entries and games from before F23 get the name they were shown under, their id name or key. */
class DisplayNameMigrationTests {

	@Test
	void fillsTheDisplayNamesOfEntriesGamesAndRequestsFromIdNamesElseKeys() throws SQLException {
		String url = EmbeddedDatabase.jdbcUrl("display_names");
		Flyway.configure().dataSource(url, "postgres", "postgres").target("14").load().migrate();
		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			statement.execute("""
					insert into tournament (id, name, settings, status, created_at)
					values ('00000000-0000-0000-0000-000000000001', 't', '{}', 'running', now());
					insert into tournament_entry (tournament_id, entrant, client, engine, engine_id_name, number, status,
					    entered_at)
					values ('00000000-0000-0000-0000-000000000001', 'p/r/Halogen-16-avx512', 'p/r', 'Halogen-16-avx512',
					        'Halogen 16.0.0', 1, 'active', now()),
					       ('00000000-0000-0000-0000-000000000001', 'p/r/quiet', 'p/r', 'quiet', null, 2, 'active', now()),
					       ('00000000-0000-0000-0000-000000000001', 'old', 'old', null, null, 3, 'active', now());
					insert into game (id, round, white_client, white_engine, white_engine_id_name, black_client,
					    black_engine, black_engine_id_name, start_fen, initial_ms, increment_ms, started_at, ended_at,
					    result, termination, pgn)
					values ('00000000-0000-0000-0000-000000000002', '1', 'p/r', 'Halogen-16-avx512', 'Halogen 16.0.0',
					        'a/l', 'sf', null, 'fen', 1000, 0, now(), now(), '1-0', 'normal', '');
					insert into tournament_request (id, tournament_id, username, client, engine, requested_at)
					values ('00000000-0000-0000-0000-000000000003', '00000000-0000-0000-0000-000000000001', 'p', 'p/r',
					        'quiet', now());
					""");
		}

		Flyway.configure().dataSource(url, "postgres", "postgres").load().migrate();

		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			assertThat(column(statement, "select display_name from tournament_entry order by number"))
				.containsExactly("Halogen 16.0.0", "quiet", "old");
			assertThat(column(statement, "select white_display_name || ' - ' || black_display_name from game"))
				.containsExactly("Halogen 16.0.0 - sf");
			assertThat(column(statement, "select display_name from tournament_request")).containsExactly("quiet");
		}
	}

	private static List<String> column(Statement statement, String query) throws SQLException {
		List<String> values = new ArrayList<>();
		try (ResultSet rows = statement.executeQuery(query)) {
			while (rows.next()) {
				values.add(rows.getString(1));
			}
		}
		return values;
	}
}
