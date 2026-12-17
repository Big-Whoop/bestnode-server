package ch.fahsel.bestnode.server.support;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * One embedded PostgreSQL per test JVM (ADR 0008: the CI runners have no Docker). Each Spring test that
 * needs the database registers its URLs with {@link #register(DynamicPropertyRegistry)}.
 */
public final class EmbeddedDatabase {

	private static EmbeddedPostgres postgres;

	private EmbeddedDatabase() {
	}

	public static void register(DynamicPropertyRegistry registry) {
		register(registry, "postgres");
	}

	/**
	 * A database of its own for the tests of accounts, which turn yolo mode off: a server whose database has users
	 * refuses yolo mode, in which the other tests run (F05).
	 */
	public static void registerAccounts(DynamicPropertyRegistry registry) {
		registerAccounts(registry, "accounts");
	}

	/** Like {@link #registerAccounts(DynamicPropertyRegistry)}, in a database of the given name. */
	public static void registerAccounts(DynamicPropertyRegistry registry, String name) {
		register(registry, database(name));
		registry.add("bestnode.account.yolo", () -> false);
	}

	/** The JDBC URL of a database of its own, created when missing, for tests that run Flyway by hand. */
	public static String jdbcUrl(String name) {
		return "jdbc:postgresql://localhost:" + start().getPort() + "/" + database(name);
	}

	private static synchronized String database(String name) {
		try (Connection connection = start().getPostgresDatabase().getConnection();
				Statement statement = connection.createStatement();
				ResultSet exists = statement.executeQuery("select 1 from pg_database where datname = '" + name + "'")) {
			if (!exists.next()) {
				statement.execute("create database " + name);
			}
			return name;
		}
		catch (SQLException e) {
			throw new IllegalStateException("the database " + name + " could not be created", e);
		}
	}

	private static void register(DynamicPropertyRegistry registry, String database) {
		int port = start().getPort();
		registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://localhost:" + port + "/" + database);
		registry.add("spring.r2dbc.username", () -> "postgres");
		registry.add("spring.r2dbc.password", () -> "postgres");
		registry.add("spring.flyway.url", () -> "jdbc:postgresql://localhost:" + port + "/" + database);
		registry.add("spring.flyway.user", () -> "postgres");
		registry.add("spring.flyway.password", () -> "postgres");
	}

	private static synchronized EmbeddedPostgres start() {
		if (postgres == null) {
			try {
				// every test class with a database of its own keeps a cached Spring context and its pool open
				postgres = EmbeddedPostgres.builder().setServerConfig("max_connections", "300").start();
			}
			catch (IOException e) {
				throw new UncheckedIOException("embedded PostgreSQL did not start", e);
			}
		}
		return postgres;
	}
}
