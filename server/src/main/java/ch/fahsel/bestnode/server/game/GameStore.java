package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.Arrays;
import java.util.function.Function;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores finished games with their moves and analysis in PostgreSQL over R2DBC, and the interrupted parts of
 * games (F06) without a result. Games in progress are written by {@link RunningGameStore}.
 */
@Component
public class GameStore {

	private static final String SUMMARY_COLUMNS = """
			g.id, g.tournament_id, g.event, g.round, g.white_client, g.white_engine, g.white_engine_id_name, g.white_display_name, g.black_client, g.black_engine,
			g.black_engine_id_name, g.black_display_name, g.start_fen, g.initial_ms, g.increment_ms, g.started_at, g.ended_at, g.result,
			g.termination, (select count(*) from game_move m where m.game_id = g.id) as moves, g.start_white_ms,
			g.start_black_ms, g.continues, g.reason, g.variant, g.adjudication::text as adjudication, g.opening::text as opening,
			(select c.id from game c where c.continues = g.id limit 1) as continued_by, g.white_load, g.black_load,
			g.play_started_at, g.time_control::text as time_control, g.black_time_control::text as black_time_control,
			g.start_white_clock_moves, g.start_black_clock_moves
			""";

	private final DatabaseClient database;

	private final TransactionalOperator transaction;

	private final JsonMapper json;

	private final SiteProperties site;

	public GameStore(DatabaseClient database, ReactiveTransactionManager transactions, JsonMapper json,
			SiteProperties site) {
		this.database = database;
		this.transaction = TransactionalOperator.create(transactions);
		this.json = json;
		this.site = site;
	}

	/**
	 * Stores a game that counts, or an interrupted part of one, once, when it has ended: the game, then its moves,
	 * in one transaction, which joins the caller's transaction if there is one.
	 */
	public Mono<Void> save(FinishedGame game) {
		return save(game, MachineLoad.UNKNOWN);
	}

	/** Stores a game as {@link #save(FinishedGame)} does, with the machine load of its sides (F20). */
	public Mono<Void> save(FinishedGame game, MachineLoad load) {
		GameSetup setup = game.setup();
		DatabaseClient.GenericExecuteSpec insert = database.sql("""
				insert into game (id, tournament_id, event, round, white_client, white_engine, white_engine_id_name,
				    white_display_name, black_client, black_engine, black_engine_id_name, black_display_name, start_fen, initial_ms, increment_ms, started_at, ended_at, result, termination, pgn,
				    continues, start_white_ms, start_black_ms, reason, variant, adjudication, opening, white_load, black_load,
				    play_started_at, time_control, black_time_control, start_white_clock_moves, start_black_clock_moves,
				    white_features_known, white_processor, white_threads, white_hash_mb, black_features_known,
				    black_processor, black_threads, black_hash_mb)
				values (:id, :tournamentId, :event, :round, :whiteClient, :whiteEngine, :whiteEngineIdName, :whiteDisplayName,
				    :blackClient, :blackEngine, :blackEngineIdName, :blackDisplayName, :startFen, :initialMs, :incrementMs, :startedAt, :endedAt, :result, :termination, :pgn,
				    :continues, :startWhiteMs, :startBlackMs, :reason, :variant, cast(:adjudication as jsonb),
				    cast(:opening as jsonb), :whiteLoad, :blackLoad, :playStartedAt, cast(:timeControl as jsonb),
				    cast(:blackTimeControl as jsonb), :startWhiteClockMoves, :startBlackClockMoves,
				    :whiteFeaturesKnown, :whiteProcessor, :whiteThreads, :whiteHashMb, :blackFeaturesKnown,
				    :blackProcessor, :blackThreads, :blackHashMb)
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
			.bind("termination", game.termination().pgn())
			.bind("pgn", Pgn.write(game, site.siteName(), load))
			.bind("variant", setup.variant().value());
		insert = setup.tournamentId() == null ? insert.bindNull("tournamentId", UUID.class)
				: insert.bind("tournamentId", setup.tournamentId());
		insert = nullable(insert, "event", setup.event());
		insert = nullable(insert, "result", game.result() == null ? null : game.result().pgn());
		insert = nullable(insert, "reason", game.reason());
		insert = nullable(insert, "adjudication",
				setup.adjudication().none() ? null : json.writeValueAsString(setup.adjudication()));
		insert = nullable(insert, "opening", setup.opening() == null ? null : json.writeValueAsString(setup.opening()));
		insert = game.playStartedAt() == null ? insert.bindNull("playStartedAt", Instant.class)
				: insert.bind("playStartedAt", game.playStartedAt());
		insert = setup.continues() == null ? insert.bindNull("continues", UUID.class)
				: insert.bind("continues", setup.continues());
		insert = load.white() == null ? insert.bindNull("whiteLoad", Short.class)
				: insert.bind("whiteLoad", load.white().shortValue());
		insert = load.black() == null ? insert.bindNull("blackLoad", Short.class)
				: insert.bind("blackLoad", load.black().shortValue());
		insert = nullable(insert, "timeControl", json.writeValueAsString(setup.timeControl()));
		insert = nullable(insert, "blackTimeControl",
				setup.blackTimeControl() == null ? null : json.writeValueAsString(setup.blackTimeControl()));
		insert = integer(insert, "startWhiteClockMoves", setup.whiteStartClockMoves());
		insert = integer(insert, "startBlackClockMoves", setup.blackStartClockMoves());
		insert = number(insert, "startWhiteMs", setup.whiteStartMs());
		insert = number(insert, "startBlackMs", setup.blackStartMs());
		insert = nullable(insert, "whiteEngineIdName", setup.white().engine().idName());
		insert = nullable(insert, "blackEngineIdName", setup.black().engine().idName());
		insert = nullable(insert, "whiteDisplayName", setup.white().shownName());
		insert = nullable(insert, "blackDisplayName", setup.black().shownName());
		insert = features(insert, "white", setup.white().features());
		insert = features(insert, "black", setup.black().features());
		Flux<Long> moves = Flux.range(0, game.moves().size())
			.concatMap(index -> insertMove(setup.id(), index + 1, game.moves().get(index)));
		return insert.then().thenMany(moves).then().as(transaction::transactional);
	}

	private Mono<Long> insertMove(UUID gameId, int ply, PlayedMove move) {
		DatabaseClient.GenericExecuteSpec insert = database.sql("""
				insert into game_move (game_id, ply, uci, san, think_ms, clock_ms, lag_credit_ms, tolerance_ms, credit_ms,
				    analysis, book)
				values (:gameId, :ply, :uci, :san, :thinkMs, :clockMs, :lagCreditMs, :toleranceMs, :creditMs,
				    cast(:analysis as jsonb), :book)
				""")
			.bind("gameId", gameId)
			.bind("ply", ply)
			.bind("uci", move.uci())
			.bind("san", move.san())
			.bind("thinkMs", move.chargedMs())
			.bind("clockMs", move.clockAfterMs())
			.bind("lagCreditMs", move.lagCreditMs())
			.bind("toleranceMs", move.toleranceMs())
			.bind("creditMs", move.creditMs())
			.bind("book", move.book());
		insert = nullable(insert, "analysis",
				move.analysis() == null ? null : json.writeValueAsString(move.analysis()));
		return insert.fetch().rowsUpdated();
	}

	private static DatabaseClient.GenericExecuteSpec number(DatabaseClient.GenericExecuteSpec spec, String name,
			Long value) {
		return value == null ? spec.bindNull(name, Long.class) : spec.bind(name, value);
	}

	/** Binds what a side ran with (F46): its processor, threads and hash, or that they are unknown. */
	private static DatabaseClient.GenericExecuteSpec features(DatabaseClient.GenericExecuteSpec spec, String side,
			Features features) {
		DatabaseClient.GenericExecuteSpec bound = spec.bind(side + "FeaturesKnown", features != null);
		bound = nullable(bound, side + "Processor", features == null ? null : features.processor());
		bound = number(bound, side + "Threads", features == null ? null : features.threads());
		return number(bound, side + "HashMb", features == null ? null : features.hashMb());
	}

	private static DatabaseClient.GenericExecuteSpec nullable(DatabaseClient.GenericExecuteSpec spec, String name,
			String value) {
		return value == null ? spec.bindNull(name, String.class) : spec.bind(name, value);
	}

	/** One page of the stored games, newest first. */
	public Flux<GameSummary> games(int page, int size) {
		return games(null, page, size);
	}

	/** One page of the stored games of a tournament, or of all games without one, newest first. */
	public Flux<GameSummary> games(UUID tournamentId, int page, int size) {
		return games(tournamentId, null, page, size);
	}

	/**
	 * One page of the stored games of a tournament, or of all games without one, newest first, of the tournaments in
	 * {@code visible} only, unless it is {@code null} (F05).
	 */
	public Flux<GameSummary> games(UUID tournamentId, Collection<UUID> visible, int page, int size) {
		List<String> conditions = new ArrayList<>();
		if (tournamentId != null) {
			conditions.add("g.tournament_id = :tournamentId");
		}
		if (visible != null) {
			conditions.add("g.tournament_id = any(:visible)");
		}
		String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
		DatabaseClient.GenericExecuteSpec select = database
			.sql("select " + SUMMARY_COLUMNS + " from game g" + where
					+ " order by g.started_at desc, g.id limit :size offset :offset")
			.bind("size", size)
			.bind("offset", (long) page * size);
		if (tournamentId != null) {
			select = select.bind("tournamentId", tournamentId);
		}
		if (visible != null) {
			select = select.bind("visible", visible.toArray(UUID[]::new));
		}
		return select.map(this::summary).all();
	}

	/**
	 * How many stored games {@link #games(UUID, Collection, int, int)} pages through: of a tournament, or all, of the
	 * tournaments in {@code visible} only, unless it is {@code null}.
	 */
	public Mono<Long> count(UUID tournamentId, Collection<UUID> visible) {
		List<String> conditions = new ArrayList<>();
		if (tournamentId != null) {
			conditions.add("tournament_id = :tournamentId");
		}
		if (visible != null) {
			conditions.add("tournament_id = any(:visible)");
		}
		String where = conditions.isEmpty() ? "" : " where " + String.join(" and ", conditions);
		DatabaseClient.GenericExecuteSpec select = database.sql("select count(*) as games from game" + where);
		if (tournamentId != null) {
			select = select.bind("tournamentId", tournamentId);
		}
		if (visible != null) {
			select = select.bind("visible", visible.toArray(UUID[]::new));
		}
		return select.map(row -> row.get("games", Long.class)).one();
	}

	/** The tournament a stored game belongs to, if the game is known and has one. */
	public Mono<Optional<UUID>> tournamentOf(UUID gameId) {
		return database.sql("select tournament_id from game where id = :id")
			.bind("id", gameId)
			.map(row -> Optional.ofNullable(row.get("tournament_id", UUID.class)))
			.one();
	}

	/** A stored game with its moves, or empty. */
	public Mono<StoredGame> game(UUID id) {
		Mono<GameSummary> summary = database.sql("select " + SUMMARY_COLUMNS + " from game g where g.id = :id")
			.bind("id", id)
			.map(this::summary)
			.one();
		Flux<PlayedMove> moves = database.sql("""
				select uci, san, think_ms, clock_ms, lag_credit_ms, tolerance_ms, credit_ms, analysis::text as analysis, book
				from game_move where game_id = :id order by ply
				""")
			.bind("id", id)
			.map(this::move)
			.all();
		return summary.zipWith(moves.collectList(), StoredGame::new);
	}

	/** The PGN of a stored game, or empty. */
	public Mono<String> pgn(UUID id) {
		return database.sql("select pgn from game where id = :id")
			.bind("id", id)
			.map(row -> row.get("pgn", String.class))
			.one();
	}

	private PlayedMove move(Readable row) {
		String analysis = row.get("analysis", String.class);
		return new PlayedMove(row.get("uci", String.class), row.get("san", String.class),
				row.get("clock_ms", Long.class), row.get("think_ms", Long.class), row.get("lag_credit_ms", Long.class),
				analysis == null ? null : json.readValue(analysis, Analysis.class), row.get("tolerance_ms", Long.class),
				row.get("credit_ms", Long.class), Boolean.TRUE.equals(row.get("book", Boolean.class)));
	}

	private GameSummary summary(Readable row) {
		String adjudication = row.get("adjudication", String.class);
		String opening = row.get("opening", String.class);
		var header = new GameHeader(row.get("id", UUID.class), row.get("tournament_id", UUID.class),
				row.get("event", String.class), row.get("round", String.class),
				new Competitor(row.get("white_client", String.class), row.get("white_engine", String.class),
						row.get("white_engine_id_name", String.class), row.get("white_display_name", String.class)),
				new Competitor(row.get("black_client", String.class), row.get("black_engine", String.class),
						row.get("black_engine_id_name", String.class), row.get("black_display_name", String.class)),
				row.get("start_fen", String.class),
				timeControl(row, json),
				row.get("started_at", Instant.class), row.get("start_white_ms", Long.class),
				row.get("start_black_ms", Long.class), row.get("continues", UUID.class),
				Variant.of(row.get("variant", String.class)).orElseThrow(),
				adjudication == null ? null : json.readValue(adjudication, Adjudication.class),
				opening == null ? null : json.readValue(opening, Opening.class),
				row.get("play_started_at", Instant.class), blackTimeControl(row, json),
				row.get("start_white_clock_moves", Integer.class), row.get("start_black_clock_moves", Integer.class));
		String result = row.get("result", String.class);
		return new GameSummary(header, result == null ? null : byPgn(Result.values(), Result::pgn, result),
				byPgn(Termination.values(), Termination::pgn, row.get("termination", String.class)),
				row.get("ended_at", Instant.class), row.get("moves", Long.class).intValue(),
				row.get("continued_by", UUID.class), row.get("reason", String.class),
				new MachineLoad(load(row, "white_load"), load(row, "black_load")));
	}

	/** White's time control as stored (F35), or base plus increment for a game stored before F35. */
	static TimeControl timeControl(Readable row, JsonMapper json) {
		String stored = row.get("time_control", String.class);
		return stored == null ? new TimeControl(row.get("initial_ms", Long.class), row.get("increment_ms", Long.class))
				: json.readValue(stored, TimeControl.class);
	}

	/** Black's own time control (F35), or {@code null} when it is white's. */
	static TimeControl blackTimeControl(Readable row, JsonMapper json) {
		String stored = row.get("black_time_control", String.class);
		return stored == null ? null : json.readValue(stored, TimeControl.class);
	}

	static DatabaseClient.GenericExecuteSpec integer(DatabaseClient.GenericExecuteSpec spec, String name,
			Integer value) {
		return value == null ? spec.bindNull(name, Integer.class) : spec.bind(name, value);
	}

	private static Integer load(Readable row, String column) {
		Short value = row.get(column, Short.class);
		return value == null ? null : value.intValue();
	}

	private static <T> T byPgn(T[] values, Function<T, String> pgn, String value) {
		return Arrays.stream(values)
			.filter(candidate -> pgn.apply(candidate).equals(value))
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("unknown value in the database: " + value));
	}
}
