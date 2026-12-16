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

/**
 * {@code V29} (F46): the counted games of rated tournaments get one setup per entrant and {@code id name} with the
 * hardware unknown; the snapshots are copied to the setup of the {@code id name} the entrant played last.
 */
class SetupMigrationTests {

	@Test
	void givesRatedGamesSetupsPerEntrantAndIdNameAndMovesTheSnapshots() throws SQLException {
		String url = EmbeddedDatabase.jdbcUrl("setups");
		Flyway.configure().dataSource(url, "postgres", "postgres").target("28").load().migrate();
		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			statement.execute("""
					insert into tournament (id, name, settings, status, created_at)
					values ('00000000-0000-0000-0000-000000000001', 'rated', '{"rated": true}', 'finished', now()),
					       ('00000000-0000-0000-0000-000000000002', 'unrated', '{}', 'finished', now());
					insert into game (id, tournament_id, round, white_client, white_engine, white_engine_id_name,
					    black_client, black_engine, black_engine_id_name, start_fen, initial_ms, increment_ms, started_at,
					    ended_at, result, termination, pgn)
					values ('00000000-0000-0000-0000-000000000011', '00000000-0000-0000-0000-000000000001', '1', 'p/r',
					        'sf', 'SF 16', 'a/l', 'b', 'B', 'fen', 1000, 0, now(), '2026-12-01T10:00:00Z', '1-0', 'normal', ''),
					       ('00000000-0000-0000-0000-000000000012', '00000000-0000-0000-0000-000000000001', '2', 'a/l',
					        'b', 'B', 'p/r', 'sf', 'SF 17', 'fen', 1000, 0, now(), '2026-12-02T10:00:00Z', '0-1', 'normal', ''),
					       ('00000000-0000-0000-0000-000000000013', '00000000-0000-0000-0000-000000000002', '1', 'p/r',
					        'sf', 'SF 17', 'a/l', 'b', 'B', 'fen', 1000, 0, now(), '2026-12-03T10:00:00Z', '1-0', 'normal', '');
					insert into tournament_game (tournament_id, round, board, game, white, black, start_fen, status, outcome,
					    termination, game_id)
					values ('00000000-0000-0000-0000-000000000001', 1, 1, 1, 'p/r/sf', 'a/l/b', 'fen', 'played', '1-0',
					        'normal', '00000000-0000-0000-0000-000000000011'),
					       ('00000000-0000-0000-0000-000000000001', 2, 1, 1, 'a/l/b', 'p/r/sf', 'fen', 'played', '0-1',
					        'normal', '00000000-0000-0000-0000-000000000012'),
					       ('00000000-0000-0000-0000-000000000002', 1, 1, 1, 'p/r/sf', 'a/l/b', 'fen', 'played', '1-0',
					        'normal', '00000000-0000-0000-0000-000000000013');
					insert into rating_snapshot (day, variant, setup, elo, error, games)
					values ('2026-12-02', 'standard', 'p/r/sf', 10, 50, 20),
					       ('2026-12-02', 'standard', 'a/l/b', -10, 50, 20),
					       ('2026-12-02', 'standard', 'gone/x/y', 0, 50, 20);
					""");
		}

		Flyway.configure().dataSource(url, "postgres", "postgres").load().migrate();

		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			assertThat(column(statement, """
					select entrant || ' ' || version || ' ' || processor_known || ' ' || options_known from setup
					order by entrant, version
					""")).containsExactly("a/l/b B false false", "p/r/sf SF 16 false false", "p/r/sf SF 17 false false");
			assertThat(column(statement, """
					select g.round || ': ' || w.version || ' - ' || b.version from game g
					join setup w on w.id = g.white_setup join setup b on b.id = g.black_setup order by g.ended_at
					""")).containsExactly("1: SF 16 - B", "2: B - SF 17");
			assertThat(column(statement, "select count(*) from game where white_setup is null")).containsExactly("1");
			assertThat(column(statement, """
					select s.entrant || ' ' || s.version from setup_rating r join setup s on s.id = r.setup
					order by s.entrant
					""")).as("the history goes to the id name played last; an entrant without games loses it")
				.containsExactly("a/l/b B", "p/r/sf SF 17");
			assertThat(column(statement, "select count(*) from pg_views where viewname = 'rated_side'"))
				.as("the migration's view does not outlast it").containsExactly("0");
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
