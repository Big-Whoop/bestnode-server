package ch.fahsel.bestnode.server.game;

import java.time.Instant;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Stores finished games in PostgreSQL over R2DBC; games in progress live only in memory. */
@Component
public class GameStore {

	private final DatabaseClient database;

	private final SiteProperties site;

	public GameStore(DatabaseClient database, SiteProperties site) {
		this.database = database;
		this.site = site;
	}

	/** Stores a game that counts, once, when it has ended. */
	Mono<Void> save(FinishedGame game) {
		GameSetup setup = game.setup();
		DatabaseClient.GenericExecuteSpec insert = database.sql("""
				insert into game (id, round, white_client, white_engine, white_engine_id_name, black_client, black_engine,
				    black_engine_id_name, start_fen, initial_ms, increment_ms, started_at, ended_at, result, termination, pgn)
				values (:id, :round, :whiteClient, :whiteEngine, :whiteEngineIdName, :blackClient, :blackEngine,
				    :blackEngineIdName, :startFen, :initialMs, :incrementMs, :startedAt, :endedAt, :result, :termination, :pgn)
				""")
			.bind("id", setup.id())
			.bind("round", setup.round())
			.bind("whiteClient", setup.white().client())
			.bind("whiteEngine", setup.white().engine().name())
			.bind("blackClient", setup.black().client())
			.bind("blackEngine", setup.black().engine().name())
			.bind("startFen", setup.startFen())
			.bind("initialMs", setup.timeControl().initialMs())
			.bind("incrementMs", setup.timeControl().incrementMs())
			.bind("startedAt", game.startedAt())
			.bind("endedAt", game.endedAt())
			.bind("result", game.result().pgn())
			.bind("termination", game.termination().pgn())
			.bind("pgn", Pgn.write(game, site.siteName()));
		insert = nullable(insert, "whiteEngineIdName", setup.white().engine().idName());
		insert = nullable(insert, "blackEngineIdName", setup.black().engine().idName());
		return insert.then();
	}

	private static DatabaseClient.GenericExecuteSpec nullable(DatabaseClient.GenericExecuteSpec spec, String name,
			String value) {
		return value == null ? spec.bindNull(name, String.class) : spec.bind(name, value);
	}

	/** The stored games, newest first. */
	public Flux<GameSummary> games() {
		return database.sql("""
				select id, white_engine, white_client, black_engine, black_client, result, termination, started_at, ended_at
				from game order by started_at desc
				""")
			.map(row -> new GameSummary(row.get("id", UUID.class),
					row.get("white_engine", String.class) + " (" + row.get("white_client", String.class) + ")",
					row.get("black_engine", String.class) + " (" + row.get("black_client", String.class) + ")",
					row.get("result", String.class), row.get("termination", String.class),
					row.get("started_at", Instant.class), row.get("ended_at", Instant.class)))
			.all();
	}

	/** The PGN of a stored game, or empty. */
	public Mono<String> pgn(UUID id) {
		return database.sql("select pgn from game where id = :id")
			.bind("id", id)
			.map(row -> row.get("pgn", String.class))
			.one();
	}
}
