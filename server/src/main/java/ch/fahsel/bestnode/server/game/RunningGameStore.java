package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes tournament games as they are played (F06): the game when it starts, then each move with the position and
 * both clocks after it, so that a restart or a crash leaves the position to continue from. A failed write is logged
 * and does not stop the game. The rows go when the game has ended and is stored ({@link #forget}).
 */
@Component
public class RunningGameStore implements GameJournal {

	private static final Logger LOG = LoggerFactory.getLogger(RunningGameStore.class);

	private final DatabaseClient database;

	private final TransactionalOperator transaction;

	private final JsonMapper json;

	public RunningGameStore(DatabaseClient database, ReactiveTransactionManager transactions, JsonMapper json) {
		this.database = database;
		this.transaction = TransactionalOperator.create(transactions);
		this.json = json;
	}

	/** Writes a tournament game that starts; a game outside a tournament is not written. */
	@Override
	public Mono<Void> started(GameSetup setup, Instant startedAt) {
		if (setup.tournamentId() == null) {
			return Mono.empty();
		}
		var spec = database.sql("""
				insert into running_game (id, tournament_id, event, round, white_client, white_engine, white_engine_id_name,
				    white_display_name, black_client, black_engine, black_engine_id_name, black_display_name, start_fen, initial_ms, increment_ms, start_white_ms,
				    start_black_ms, multi_pv, ponder, continues, started_at, fen, white_ms, black_ms, variant, adjudication,
				    opening, time_control, black_time_control, start_white_clock_moves, start_black_clock_moves)
				values (:id, :tournamentId, :event, :round, :whiteClient, :whiteEngine, :whiteEngineIdName, :whiteDisplayName,
				    :blackClient, :blackEngine, :blackEngineIdName, :blackDisplayName, :startFen, :initialMs, :incrementMs, :startWhiteMs, :startBlackMs,
				    :multiPv, :ponder, :continues, :startedAt, :fen, :whiteMs, :blackMs, :variant,
				    cast(:adjudication as jsonb), cast(:opening as jsonb), cast(:timeControl as jsonb),
				    cast(:blackTimeControl as jsonb), :startWhiteClockMoves, :startBlackClockMoves)
				on conflict (id) do nothing
				""")
			.bind("id", setup.id())
			.bind("tournamentId", setup.tournamentId())
			.bind("round", setup.round())
			.bind("whiteClient", setup.white().client())
			.bind("whiteEngine", setup.white().engine().name())
			.bind("blackClient", setup.black().client())
			.bind("blackEngine", setup.black().engine().name())
			.bind("startFen", setup.startFen())
			.bind("fen", setup.startFen())
			.bind("initialMs", setup.timeControl().initialMs())
			.bind("incrementMs", setup.timeControl().incrementMs())
			.bind("multiPv", setup.multiPv())
			.bind("ponder", setup.ponder())
			.bind("startedAt", startedAt)
			.bind("whiteMs", setup.startMs(Color.WHITE))
			.bind("blackMs", setup.startMs(Color.BLACK))
			.bind("variant", setup.variant().value());
		spec = text(spec, "event", setup.event());
		spec = text(spec, "adjudication",
				setup.adjudication().none() ? null : json.writeValueAsString(setup.adjudication()));
		spec = text(spec, "opening", setup.opening() == null ? null : json.writeValueAsString(setup.opening()));
		spec = text(spec, "whiteEngineIdName", setup.white().engine().idName());
		spec = text(spec, "blackEngineIdName", setup.black().engine().idName());
		spec = text(spec, "whiteDisplayName", setup.white().shownName());
		spec = text(spec, "blackDisplayName", setup.black().shownName());
		spec = text(spec, "timeControl", json.writeValueAsString(setup.timeControl()));
		spec = text(spec, "blackTimeControl",
				setup.blackTimeControl() == null ? null : json.writeValueAsString(setup.blackTimeControl()));
		spec = GameStore.integer(spec, "startWhiteClockMoves", setup.whiteStartClockMoves());
		spec = GameStore.integer(spec, "startBlackClockMoves", setup.blackStartClockMoves());
		spec = number(spec, "startWhiteMs", setup.whiteStartMs());
		spec = number(spec, "startBlackMs", setup.blackStartMs());
		spec = setup.continues() == null ? spec.bindNull("continues", UUID.class) : spec.bind("continues", setup.continues());
		return logged(spec.then(), setup.id(), "its start");
	}

	/** Writes a move of a tournament game with the position and the clocks after it. */
	@Override
	public Mono<Void> moved(GameSetup setup, GameEvent.MoveMade made) {
		if (setup.tournamentId() == null) {
			return Mono.empty();
		}
		PlayedMove move = made.move();
		var insert = database.sql("""
				insert into running_game_move (game_id, ply, uci, san, think_ms, clock_ms, lag_credit_ms, tolerance_ms, credit_ms,
				    analysis, book)
				values (:gameId, :ply, :uci, :san, :thinkMs, :clockMs, :lagCreditMs, :toleranceMs, :creditMs,
				    cast(:analysis as jsonb), :book)
				on conflict (game_id, ply) do nothing
				""")
			.bind("gameId", setup.id())
			.bind("ply", made.ply())
			.bind("uci", move.uci())
			.bind("san", move.san())
			.bind("thinkMs", move.chargedMs())
			.bind("clockMs", move.clockAfterMs())
			.bind("lagCreditMs", move.lagCreditMs())
			.bind("toleranceMs", move.toleranceMs())
			.bind("creditMs", move.creditMs())
			.bind("book", move.book());
		insert = text(insert, "analysis", move.analysis() == null ? null : json.writeValueAsString(move.analysis()));
		Mono<Void> position = database
			.sql("update running_game set fen = :fen, white_ms = :whiteMs, black_ms = :blackMs where id = :id")
			.bind("fen", made.fen())
			.bind("whiteMs", made.whiteMs())
			.bind("blackMs", made.blackMs())
			.bind("id", setup.id())
			.then();
		return logged(insert.then().then(position).as(transaction::transactional), setup.id(), "move " + made.ply());
	}

	/** Notes when the first clock of a tournament game started, so that a restart keeps where its duration counts from. */
	@Override
	public Mono<Void> playStarted(GameSetup setup, Instant at) {
		if (setup.tournamentId() == null) {
			return Mono.empty();
		}
		return logged(database.sql("update running_game set play_started_at = :at where id = :id")
			.bind("at", at)
			.bind("id", setup.id())
			.then(), setup.id(), "the start of its clock");
	}

	/**
	 * Marks a tournament game held by a pause since {@code since} (F24), so that a restart keeps it. Emits whether the
	 * game and all its moves are written: writes are logged and not repeated, so an earlier one may be missing (F53).
	 */
	@Override
	public Mono<Boolean> held(GameSetup setup, Instant since, int moves) {
		if (setup.tournamentId() == null) {
			return Mono.just(true);
		}
		return database.sql("""
				update running_game set held_since = :since where id = :id
				returning (select count(*) from running_game_move where game_id = :id) as written
				""")
			.bind("since", since)
			.bind("id", setup.id())
			.map(row -> row.get("written", Long.class))
			.one()
			.map(written -> written == moves)
			.defaultIfEmpty(false)
			.doOnNext(whole -> {
				if (!whole) {
					LOG.error("Game {} is held but not written whole; an update waits for it", setup.id());
				}
			})
			.onErrorResume(error -> {
				LOG.error("Writing the pause of game {} failed; an update waits for it: {}", setup.id(),
						error.getMessage(), error);
				return Mono.just(false);
			});
	}

	/** The held game went on: it is no longer held, and the pause is kept for its PGN (F24). */
	@Override
	public Mono<Void> resumed(GameSetup setup, GamePause pause) {
		if (setup.tournamentId() == null) {
			return Mono.empty();
		}
		return logged(database
			.sql("update running_game set held_since = null, pauses = pauses || cast(:pause as jsonb) where id = :id")
			.bind("pause", json.writeValueAsString(List.of(pause)))
			.bind("id", setup.id())
			.then(), setup.id(), "the end of its pause");
	}

	/** Deletes a game's rows once it has ended; joins the caller's transaction. */
	public Mono<Void> forget(UUID gameId) {
		return database.sql("delete from running_game where id = :id").bind("id", gameId).then();
	}

	/** Every game left behind by an earlier run, with its moves. */
	public Flux<RunningGame> load() {
		Mono<Map<UUID, List<PlayedMove>>> moves = database.sql("""
				select game_id, uci, san, think_ms, clock_ms, lag_credit_ms, tolerance_ms, credit_ms, analysis::text as analysis,
				    book
				from running_game_move order by game_id, ply
				""")
			.map(row -> Map.entry(row.get("game_id", UUID.class), move(row)))
			.all()
			.collect(HashMap::new, (map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>())
				.add(pair.getValue()));
		return moves.flatMapMany(byGame -> database.sql("""
				select *, adjudication::text as adjudication_json, opening::text as opening_json, pauses::text as pauses_json,
				    time_control::text as time_control_json, black_time_control::text as black_time_control_json
				from running_game
				""")
			.map(row -> game(row, byGame.getOrDefault(row.get("id", UUID.class), List.of())))
			.all());
	}

	private RunningGame game(Readable row, List<PlayedMove> moves) {
		String adjudication = row.get("adjudication_json", String.class);
		String opening = row.get("opening_json", String.class);
		String timeControl = row.get("time_control_json", String.class);
		String blackTimeControl = row.get("black_time_control_json", String.class);
		var setup = new GameSetup(row.get("id", UUID.class), row.get("tournament_id", UUID.class),
				row.get("event", String.class), row.get("round", String.class),
				new RecordedPlayer(row.get("white_client", String.class), row.get("white_engine", String.class),
						row.get("white_engine_id_name", String.class), row.get("white_display_name", String.class)),
				new RecordedPlayer(row.get("black_client", String.class), row.get("black_engine", String.class),
						row.get("black_engine_id_name", String.class), row.get("black_display_name", String.class)),
				row.get("start_fen", String.class),
				timeControl == null
						? new TimeControl(row.get("initial_ms", Long.class), row.get("increment_ms", Long.class))
						: json.readValue(timeControl, TimeControl.class),
				row.get("multi_pv", Integer.class), row.get("ponder", Boolean.class), row.get("start_white_ms", Long.class),
				row.get("start_black_ms", Long.class), row.get("continues", UUID.class),
				Variant.of(row.get("variant", String.class)).orElseThrow(),
				adjudication == null ? null : json.readValue(adjudication, Adjudication.class),
				opening == null ? null : json.readValue(opening, Opening.class),
				blackTimeControl == null ? null : json.readValue(blackTimeControl, TimeControl.class),
				row.get("start_white_clock_moves", Integer.class), row.get("start_black_clock_moves", Integer.class));
		String pauses = row.get("pauses_json", String.class);
		return new RunningGame(setup, row.get("started_at", Instant.class), row.get("fen", String.class),
				row.get("white_ms", Long.class), row.get("black_ms", Long.class), moves,
				row.get("held_since", Instant.class),
				pauses == null ? List.of() : List.of(json.readValue(pauses, GamePause[].class)),
				row.get("play_started_at", Instant.class));
	}

	private PlayedMove move(Readable row) {
		String analysis = row.get("analysis", String.class);
		return new PlayedMove(row.get("uci", String.class), row.get("san", String.class),
				row.get("clock_ms", Long.class), row.get("think_ms", Long.class), row.get("lag_credit_ms", Long.class),
				analysis == null ? null : json.readValue(analysis, Analysis.class), row.get("tolerance_ms", Long.class),
				row.get("credit_ms", Long.class), Boolean.TRUE.equals(row.get("book", Boolean.class)));
	}

	private static Mono<Void> logged(Mono<Void> write, UUID gameId, String what) {
		return write.onErrorResume(error -> {
			LOG.error("Writing {} of game {} failed; a restart now would lose it: {}", what, gameId, error.getMessage(),
					error);
			return Mono.empty();
		});
	}

	private static DatabaseClient.GenericExecuteSpec text(DatabaseClient.GenericExecuteSpec spec, String name,
			String value) {
		return value == null ? spec.bindNull(name, String.class) : spec.bind(name, value);
	}

	private static DatabaseClient.GenericExecuteSpec number(DatabaseClient.GenericExecuteSpec spec, String name,
			Long value) {
		return value == null ? spec.bindNull(name, Long.class) : spec.bind(name, value);
	}
}
