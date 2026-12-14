package ch.fahsel.bestnode.server.book;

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

/** {@code V17}: the openings of books uploaded before move into chunks of 1 000 with the same numbers. */
class BookChunkMigrationTests {

	@Test
	void movesTheOpeningsOfEachBookIntoChunksKeepingTheirNumbers() throws SQLException {
		String url = EmbeddedDatabase.jdbcUrl("book_chunk_migration");
		Flyway.configure().dataSource(url, "postgres", "postgres").target("16").load().migrate();
		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			statement.execute("""
					insert into opening_book (id, owner, name, format, variant, openings, skipped, uploaded_at)
					values ('00000000-0000-0000-0000-000000000001', 'p', 'big', 'pgn', 'standard', 1001, 0, now()),
					       ('00000000-0000-0000-0000-000000000002', 'p', 'small', 'epd', 'standard', 1, 0, now());
					insert into book_opening (book_id, number, start_fen, moves, name)
					select '00000000-0000-0000-0000-000000000001', n, 'fen ' || n, case when n = 1001 then 'e2e4 e7e5' else '' end,
					       case when n = 2 then 'Two' end
					from generate_series(1, 1001) as n;
					insert into book_opening (book_id, number, start_fen, moves, name)
					values ('00000000-0000-0000-0000-000000000002', 1, 'only', '', 'Only');
					""");
		}

		Flyway.configure().dataSource(url, "postgres", "postgres").load().migrate();

		try (Connection connection = DriverManager.getConnection(url, "postgres", "postgres");
				Statement statement = connection.createStatement()) {
			assertThat(column(statement, """
					select book_id || ' ' || first || ' ' || cardinality(fens) || ' ' || cardinality(moves) || ' '
					    || cardinality(names) from book_chunk order by book_id, first
					""")).containsExactly("00000000-0000-0000-0000-000000000001 1 1000 1000 1000",
							"00000000-0000-0000-0000-000000000001 1001 1 1 1",
							"00000000-0000-0000-0000-000000000002 1 1 1 1");
			assertThat(column(statement, """
					select fens[1] || '|' || fens[2] || '|' || coalesce(names[1], '-') || '|' || names[2] || '|' || fens[1000]
					from book_chunk where first = 1 and book_id = '00000000-0000-0000-0000-000000000001'
					""")).containsExactly("fen 1|fen 2|-|Two|fen 1000");
			assertThat(column(statement, "select fens[1] || '|' || moves[1] from book_chunk where first = 1001"))
				.containsExactly("fen 1001|e2e4 e7e5");
			assertThat(column(statement, "select names[1] from book_chunk where book_id = '00000000-0000-0000-0000-000000000002'"))
				.containsExactly("Only");
			assertThat(column(statement, "select count(*) from information_schema.tables where table_name = 'book_opening'"))
				.containsExactly("0");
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
