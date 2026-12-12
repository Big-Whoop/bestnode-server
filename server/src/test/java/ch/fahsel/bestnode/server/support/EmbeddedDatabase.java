package ch.fahsel.bestnode.server.support;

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
		int port = start().getPort();
		registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://localhost:" + port + "/postgres");
		registry.add("spring.r2dbc.username", () -> "postgres");
		registry.add("spring.r2dbc.password", () -> "postgres");
		registry.add("spring.flyway.url", () -> "jdbc:postgresql://localhost:" + port + "/postgres");
		registry.add("spring.flyway.user", () -> "postgres");
		registry.add("spring.flyway.password", () -> "postgres");
	}

	private static synchronized EmbeddedPostgres start() {
		if (postgres == null) {
			try {
				postgres = EmbeddedPostgres.builder().start();
			}
			catch (IOException e) {
				throw new UncheckedIOException("embedded PostgreSQL did not start", e);
			}
		}
		return postgres;
	}
}
