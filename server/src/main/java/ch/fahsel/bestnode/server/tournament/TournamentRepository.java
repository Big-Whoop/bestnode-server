package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.game.GameStore;
import ch.fahsel.bestnode.server.game.Opening;
import ch.fahsel.bestnode.server.game.RunningGame;
import ch.fahsel.bestnode.server.game.RunningGameStore;
import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Tournaments, entries and their schedule in PostgreSQL over R2DBC. */
@Component
class TournamentRepository {

	/** The scope of the site's pause in the table {@code pause}. */
	private static final String SITE = "site";

	private final DatabaseClient database;

	private final TransactionalOperator transaction;

	private final JsonMapper json;

	private final GameStore games;

	private final RunningGameStore running;

	TournamentRepository(DatabaseClient database, ReactiveTransactionManager transactions, JsonMapper json,
			GameStore games, RunningGameStore running) {
		this.database = database;
		this.transaction = TransactionalOperator.create(transactions);
		this.json = json;
		this.games = games;
		this.running = running;
	}

	/** The games an earlier run was playing when it stopped without ending them (F06). */
	Mono<List<RunningGame>> leftBehind() {
		return running.load().collectList();
	}

	/** The pauses admins set (F24) and the server's own for an update (F53). */
	Mono<Pauses> pauses() {
		return adminPauses().zipWith(hold().map(Optional::of).defaultIfEmpty(Optional.empty()),
				(pauses, hold) -> new Pauses(pauses.site(), pauses.tournaments(), hold.orElse(null)));
	}

	private Mono<UpdateHold> hold() {
		return database.sql("select kind, since, until, clients::text as clients, lifted_at from update_hold")
			.map(row -> new UpdateHold(UpdateHold.Kind.of(row.get("kind", String.class)), row.get("since", Instant.class),
					row.get("until", Instant.class),
					Set.of(json.readValue(row.get("clients", String.class), String[].class)),
					row.get("lifted_at", Instant.class)))
			.one();
	}

	private Mono<Void> saveHold(UpdateHold hold) {
		if (hold == null) {
			return database.sql("delete from update_hold").then();
		}
		var spec = database.sql("""
				insert into update_hold (kind, since, until, clients, lifted_at)
				values (:kind, :since, :until, cast(:clients as jsonb), :liftedAt)
				on conflict (id) do update set kind = excluded.kind, since = excluded.since, until = excluded.until,
				    clients = excluded.clients, lifted_at = excluded.lifted_at
				""")
			.bind("kind", hold.kind().value())
			.bind("since", hold.since())
			.bind("clients", json.writeValueAsString(hold.clients()));
		return instant(instant(spec, "until", hold.until()), "liftedAt", hold.liftedAt()).then();
	}

	private Mono<Pauses> adminPauses() {
		return database.sql("select scope, mode, since, set_by from pause")
			.map(row -> Map.entry(row.get("scope", String.class),
					new Pause(PauseMode.of(row.get("mode", String.class)), row.get("since", Instant.class),
							row.get("set_by", String.class))))
			.all()
			.collectList()
			.map(rows -> {
				Pause site = null;
				Map<UUID, Pause> own = new HashMap<>();
				for (var row : rows) {
					if (SITE.equals(row.getKey())) {
						site = row.getValue();
					}
					else {
						own.put(UUID.fromString(row.getKey()), row.getValue());
					}
				}
				return new Pauses(site, own, null);
			});
	}

	/** The latest scheduled update (F27), or empty when there never was one. */
	Mono<SiteUpdate> latestUpdate() {
		return database.sql("""
				select id, state, at, server_version, client_version, set_by, created_at, outcome, finished_at,
				    started_by, minimum_protocol
				from site_update order by created_at desc limit 1
				""")
			.map(row -> new SiteUpdate(row.get("id", UUID.class), SiteUpdate.State.of(row.get("state", String.class)),
					row.get("at", Instant.class), row.get("server_version", String.class),
					row.get("client_version", String.class), row.get("set_by", String.class),
					row.get("created_at", Instant.class), row.get("outcome", String.class),
					row.get("finished_at", Instant.class), "early-access".equals(row.get("started_by", String.class)),
					row.get("minimum_protocol", String.class)))
			.one();
	}

	private Mono<Void> saveUpdate(SiteUpdate update) {
		var spec = database.sql("""
				insert into site_update (id, state, at, server_version, client_version, set_by, created_at, outcome,
				    finished_at, started_by, minimum_protocol)
				values (:id, :state, :at, :serverVersion, :clientVersion, :by, :createdAt, :outcome, :finishedAt,
				    :startedBy, :minimumProtocol)
				on conflict (id) do update set state = excluded.state, at = excluded.at,
				    server_version = excluded.server_version, client_version = excluded.client_version,
				    set_by = excluded.set_by, outcome = excluded.outcome, finished_at = excluded.finished_at,
				    started_by = excluded.started_by, minimum_protocol = excluded.minimum_protocol
				""")
			.bind("id", update.id())
			.bind("startedBy", update.earlyAccess() ? "early-access" : "admin")
			.bind("state", update.state().value())
			.bind("at", update.at())
			.bind("createdAt", update.createdAt());
		spec = text(spec, "serverVersion", update.serverVersion());
		spec = text(spec, "clientVersion", update.clientVersion());
		spec = text(spec, "by", update.by());
		spec = text(spec, "outcome", update.outcome());
		spec = text(spec, "minimumProtocol", update.minimumProtocol());
		spec = instant(spec, "finishedAt", update.finishedAt());
		return spec.then();
	}

	private Mono<Void> savePause(UUID id, Pause pause) {
		String scope = id == null ? SITE : id.toString();
		if (pause == null) {
			return database.sql("delete from pause where scope = :scope").bind("scope", scope).then();
		}
		var spec = database.sql("""
				insert into pause (scope, mode, since, set_by) values (:scope, :mode, :since, :by)
				on conflict (scope) do update set mode = excluded.mode, since = excluded.since, set_by = excluded.set_by
				""").bind("scope", scope).bind("mode", pause.mode().value()).bind("since", pause.since());
		return (pause.by() == null ? spec.bindNull("by", String.class) : spec.bind("by", pause.by())).then();
	}

	/** Every tournament with its entries and schedule. */
	Mono<List<Tournament>> load() {
		Mono<Map<UUID, List<Entry>>> entries = database.sql("""
				select tournament_id, client, engine, engine_id_name, number, status, withdrawn_reason, withdrawn_at, entered_at,
				    slot, auto, display_name, seed
				from tournament_entry
				""").map(row -> Map.entry(row.get("tournament_id", UUID.class), entry(row))).all().collect(
				HashMap::new, (map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		Mono<Map<UUID, List<Pairing>>> pairings = database.sql("""
				select tournament_id, round, board, game, white, black, start_fen, status, outcome, termination, game_id,
				    resume_fen, resume_white_ms, resume_black_ms, interrupted_by, interruption, resume_ready,
				    opening::text as opening, resume_white_clock_moves, resume_black_clock_moves
				from tournament_game
				""").map(row -> Map.entry(row.get("tournament_id", UUID.class), pairing(row))).all().collect(
				HashMap::new, (map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		Mono<Map<UUID, List<SlotRequest>>> requests = database.sql("""
				select id, tournament_id, username, client, engine, requested_at, display_name from tournament_request
				order by requested_at
				""").map(row -> Map.entry(row.get("tournament_id", UUID.class),
				new SlotRequest(row.get("id", UUID.class), row.get("username", String.class), row.get("client", String.class),
						row.get("engine", String.class), row.get("requested_at", Instant.class),
						row.get("display_name", String.class))))
			.all()
			.collect(HashMap::new,
					(map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		Mono<Map<UUID, List<Filler>>> fillers = database.sql("""
				select id, tournament_id, username, client, engine, added_at, display_name from tournament_filler
				order by added_at
				""").map(row -> Map.entry(row.get("tournament_id", UUID.class),
				new Filler(row.get("id", UUID.class), row.get("username", String.class), row.get("client", String.class),
						row.get("engine", String.class), row.get("added_at", Instant.class),
						row.get("display_name", String.class))))
			.all()
			.collect(HashMap::new,
					(map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		Mono<Map<UUID, List<StartPosition>>> positions = database.sql("""
				select tournament_id, fen, opening::text as opening from tournament_position order by tournament_id, number
				""").map(row -> {
			String opening = row.get("opening", String.class);
			return Map.entry(row.get("tournament_id", UUID.class), new StartPosition(row.get("fen", String.class),
					opening == null ? null : json.readValue(opening, Opening.class)));
		}).all().collect(HashMap::new,
				(map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		Flux<Row> rows = database.sql("""
				select t.id, t.settings::text as settings, t.status, t.created_at, t.started_at, t.ended_at, t.owner_id,
				    u.username as owner, t.queued_at, t.queue_refused_at, t.queue_refusal, t.series_id, t.note, t.rotation_id
				from tournament t left join app_user u on u.id = t.owner_id
				""")
			.map(row -> new Row(row.get("id", UUID.class),
					json.readValue(row.get("settings", String.class), TournamentSettings.class),
					TournamentStatus.of(row.get("status", String.class)), row.get("created_at", Instant.class),
					row.get("started_at", Instant.class), row.get("ended_at", Instant.class),
					row.get("owner_id", UUID.class), row.get("owner", String.class), row.get("queued_at", Instant.class),
					row.get("queue_refused_at", Instant.class) == null ? null
							: new Tournament.QueueRefusal(row.get("queue_refused_at", Instant.class),
									row.get("queue_refusal", String.class)),
					row.get("series_id", UUID.class), row.get("note", String.class),
					row.get("rotation_id", UUID.class)))
			.all();
		return Mono.zip(rows.collectList(), entries, pairings, requests, fillers, positions)
			.map(all -> all.getT1()
				.stream()
				.map(row -> new Tournament(row.id(), row.settings(), row.status(), row.createdAt(), row.startedAt(),
						row.endedAt(), all.getT2().getOrDefault(row.id(), List.of()),
						all.getT3().getOrDefault(row.id(), List.of()), row.ownerId(), row.owner(),
						all.getT4().getOrDefault(row.id(), List.of()), all.getT5().getOrDefault(row.id(), List.of()),
						row.queuedAt(), row.queueRefusal(), row.seriesId(), row.note(),
						all.getT6().getOrDefault(row.id(), List.of()), row.rotationId()))
				.toList());
	}

	/** Carries out the writes in order, in one transaction. */
	Mono<Void> write(List<Effects.Write> writes) {
		if (writes.isEmpty()) {
			return Mono.empty();
		}
		return Flux.fromIterable(writes).concatMap(this::write).then().as(transaction::transactional);
	}

	/** The PGN of every played game of a tournament, in playing order. */
	Flux<String> pgns(UUID tournamentId) {
		return database.sql("""
				select g.pgn from tournament_game t join game g on g.id = t.game_id
				where t.tournament_id = :id and t.status = 'played'
				order by t.round, t.board, t.game
				""").bind("id", tournamentId).map(row -> row.get("pgn", String.class)).all();
	}

	private Mono<Void> write(Effects.Write write) {
		return switch (write) {
			case Effects.SaveTournament(Tournament tournament) -> saveTournament(tournament);
			case Effects.SaveEntry(UUID id, Entry entry) -> saveEntry(id, entry);
			case Effects.DeleteEntry(UUID id, String entrant) -> database
				.sql("delete from tournament_entry where tournament_id = :id and entrant = :entrant")
				.bind("id", id)
				.bind("entrant", entrant)
				.then();
			case Effects.BindEntry(UUID id, String former, Entry entry) -> bindEntry(id, former, entry);
			case Effects.SavePositions(UUID id, List<StartPosition> positions) -> savePositions(id, positions);
			case Effects.SavePairings(UUID id, List<Pairing> pairings) ->
				Flux.fromIterable(pairings).concatMap(pairing -> savePairing(id, pairing)).then();
			case Effects.SaveGame(var game, var load) -> games.save(game, load);
			case Effects.ForgetRunningGame(UUID gameId) -> running.forget(gameId);
			case Effects.SaveRequest(UUID id, SlotRequest request) -> database.sql("""
					insert into tournament_request (id, tournament_id, username, client, engine, requested_at, display_name)
					values (:id, :tournament, :username, :client, :engine, :at, :displayName)
					""").bind("id", request.id()).bind("tournament", id).bind("username", request.user())
				.bind("client", request.client()).bind("engine", request.engine()).bind("at", request.requestedAt())
				.bind("displayName", request.displayName() == null ? request.engine() : request.displayName())
				.then();
			case Effects.DeleteRequest(UUID requestId) ->
				database.sql("delete from tournament_request where id = :id").bind("id", requestId).then();
			case Effects.SaveFiller(UUID id, Filler filler) -> database.sql("""
					insert into tournament_filler (id, tournament_id, username, client, engine, added_at, display_name)
					values (:id, :tournament, :username, :client, :engine, :at, :displayName)
					""").bind("id", filler.id()).bind("tournament", id).bind("username", filler.user())
				.bind("client", filler.client()).bind("engine", filler.engine()).bind("at", filler.addedAt())
				.bind("displayName", filler.displayName() == null ? filler.engine() : filler.displayName())
				.then();
			case Effects.DeleteFiller(UUID fillerId) ->
				database.sql("delete from tournament_filler where id = :id").bind("id", fillerId).then();
			case Effects.SavePause(UUID id, Pause pause) -> savePause(id, pause);
			case Effects.SaveUpdate(SiteUpdate update) -> saveUpdate(update);
			case Effects.SaveHold(UpdateHold hold) -> saveHold(hold);
			case Effects.SaveSeries(Series series) -> saveSeries(series);
			case Effects.DeleteSeries(UUID id) -> database.sql("delete from series where id = :id").bind("id", id).then();
			case Effects.SaveRotation(Rotation rotation) -> saveRotation(rotation);
			case Effects.SaveDue(SeriesDue due) -> saveDue(due);
			case Effects.DeleteDue(UUID seriesId, Instant due) ->
				database.sql("delete from series_due where series_id = :series and due = :due")
					.bind("series", seriesId)
					.bind("due", due)
					.then();
			// its games first (their moves go with them): they refer to the tournament
			case Effects.DeleteTournament(UUID id) -> database.sql("delete from game where tournament_id = :id")
				.bind("id", id)
				.then()
				.then(database.sql("delete from tournament where id = :id").bind("id", id).then());
		};
	}

	private Mono<Void> saveTournament(Tournament tournament) {
		var spec = database.sql("""
				insert into tournament (id, name, settings, status, created_at, started_at, ended_at, owner_id, queued_at,
				    queue_refused_at, queue_refusal, series_id, note, rotation_id)
				values (:id, :name, cast(:settings as jsonb), :status, :createdAt, :startedAt, :endedAt, :ownerId, :queuedAt,
				    :queueRefusedAt, :queueRefusal, :seriesId, :note, :rotationId)
				on conflict (id) do update set name = excluded.name, settings = excluded.settings, status = excluded.status,
				    started_at = excluded.started_at, ended_at = excluded.ended_at, queued_at = excluded.queued_at,
				    queue_refused_at = excluded.queue_refused_at, queue_refusal = excluded.queue_refusal,
				    series_id = excluded.series_id, note = excluded.note, owner_id = excluded.owner_id,
				    rotation_id = excluded.rotation_id
				""")
			.bind("id", tournament.id())
			.bind("name", tournament.settings().name())
			.bind("settings", json.writeValueAsString(tournament.settings()))
			.bind("status", tournament.status().value())
			.bind("createdAt", tournament.createdAt());
		spec = instant(spec, "startedAt", tournament.startedAt());
		spec = instant(spec, "endedAt", tournament.endedAt());
		spec = instant(spec, "queuedAt", tournament.queuedAt());
		Tournament.QueueRefusal refusal = tournament.queueRefusal();
		spec = instant(spec, "queueRefusedAt", refusal == null ? null : refusal.at());
		spec = refusal == null ? spec.bindNull("queueRefusal", String.class) : spec.bind("queueRefusal", refusal.reason());
		spec = tournament.ownerId() == null ? spec.bindNull("ownerId", UUID.class) : spec.bind("ownerId", tournament.ownerId());
		spec = tournament.seriesId() == null ? spec.bindNull("seriesId", UUID.class)
				: spec.bind("seriesId", tournament.seriesId());
		spec = uuid(spec, "rotationId", tournament.rotationId());
		spec = text(spec, "note", tournament.note());
		return spec.then();
	}

	/** The users who are blocked and not closed (F42). */
	Mono<Set<UUID>> blockedOwners() {
		return database.sql("select id from app_user where disabled and closed_at is null")
			.map(row -> row.get("id", UUID.class))
			.all()
			.collect(Collectors.toSet());
	}

	/** Every series (F34). */
	Mono<List<Series>> series() {
		return database.sql("""
				select s.id, s.owner_id, u.username as owner, s.name, s.settings::text as settings, s.rule::text as rule,
				    s.opens_before, s.late_start, s.wait_for_previous, s.state, s.after, s.created_at, s.changed_at
				from series s left join app_user u on u.id = s.owner_id
				order by s.created_at
				""")
			.map(row -> new Series(row.get("id", UUID.class), row.get("owner_id", UUID.class),
					row.get("owner", String.class), row.get("name", String.class),
					json.readValue(row.get("settings", String.class), TournamentSettings.class),
					json.readValue(row.get("rule", String.class), SeriesRule.class), row.get("opens_before", Integer.class),
					row.get("late_start", Integer.class), Boolean.TRUE.equals(row.get("wait_for_previous", Boolean.class)),
					Series.State.of(row.get("state", String.class)), row.get("after", Instant.class),
					row.get("created_at", Instant.class), row.get("changed_at", Instant.class)))
			.all()
			.collectList();
	}

	/** Every rotation with its members (F52). */
	Mono<List<Rotation>> rotations() {
		Mono<Map<UUID, List<Rotation.Member>>> members = database
			.sql("select rotation_id, series_id, active from rotation_member order by rotation_id, position")
			.map(row -> Map.entry(row.get("rotation_id", UUID.class), new Rotation.Member(row.get("series_id", UUID.class),
					Boolean.TRUE.equals(row.get("active", Boolean.class)))))
			.all()
			.collect(HashMap::new,
					(map, pair) -> map.computeIfAbsent(pair.getKey(), id -> new ArrayList<>()).add(pair.getValue()));
		return members.flatMap(found -> database.sql("""
				select r.id, r.owner_id, u.username as owner, r.name, r.next_series_id, r.first_start, r.first_after,
				    r.break_minutes, r.pass_over, r.opens_before, r.state, r.created_at, r.changed_at
				from rotation r left join app_user u on u.id = r.owner_id
				order by r.created_at
				""")
			.map(row -> new Rotation(row.get("id", UUID.class), row.get("owner_id", UUID.class),
					row.get("owner", String.class), row.get("name", String.class),
					found.getOrDefault(row.get("id", UUID.class), List.of()), row.get("next_series_id", UUID.class),
					row.get("first_start", Instant.class), row.get("first_after", UUID.class),
					row.get("break_minutes", Integer.class), row.get("pass_over", Integer.class),
					row.get("opens_before", Integer.class), Series.State.of(row.get("state", String.class)),
					row.get("created_at", Instant.class), row.get("changed_at", Instant.class)))
			.all()
			.collectList());
	}

	private Mono<Void> saveRotation(Rotation rotation) {
		var spec = database.sql("""
				insert into rotation (id, owner_id, name, next_series_id, first_start, first_after, break_minutes, pass_over,
				    opens_before, state, created_at, changed_at)
				values (:id, :ownerId, :name, :next, :firstStart, :firstAfter, :breakMinutes, :passOver, :opensBefore, :state,
				    :createdAt, :changedAt)
				on conflict (id) do update set owner_id = excluded.owner_id, name = excluded.name,
				    next_series_id = excluded.next_series_id, first_start = excluded.first_start,
				    first_after = excluded.first_after, break_minutes = excluded.break_minutes,
				    pass_over = excluded.pass_over, opens_before = excluded.opens_before, state = excluded.state,
				    changed_at = excluded.changed_at
				""")
			.bind("id", rotation.id())
			.bind("name", rotation.name())
			.bind("breakMinutes", rotation.breakMinutes())
			.bind("opensBefore", rotation.opensBeforeMinutes())
			.bind("state", rotation.state().value())
			.bind("createdAt", rotation.createdAt())
			.bind("changedAt", rotation.changedAt());
		spec = uuid(spec, "ownerId", rotation.ownerId());
		spec = uuid(spec, "next", rotation.next());
		spec = uuid(spec, "firstAfter", rotation.firstAfter());
		spec = instant(spec, "firstStart", rotation.firstStart());
		spec = integer(spec, "passOver", rotation.passOverMinutes());
		return spec.then()
			.then(database.sql("delete from rotation_member where rotation_id = :id").bind("id", rotation.id()).then())
			.then(Flux.range(0, rotation.members().size())
				.concatMap(position -> database.sql("""
						insert into rotation_member (rotation_id, series_id, position, active)
						values (:id, :series, :position, :active)
						""")
					.bind("id", rotation.id())
					.bind("series", rotation.members().get(position).seriesId())
					.bind("position", position)
					.bind("active", rotation.members().get(position).active())
					.then())
				.then());
	}

	/** What became of the series' due times (F34). */
	Mono<List<SeriesDue>> dues() {
		return database.sql("select series_id, due, state, tournament_id, number from series_due")
			.map(row -> new SeriesDue(row.get("series_id", UUID.class), row.get("due", Instant.class),
					SeriesDue.State.of(row.get("state", String.class)), row.get("tournament_id", UUID.class),
					row.get("number", Integer.class)))
			.all()
			.collectList();
	}

	private Mono<Void> saveSeries(Series series) {
		var spec = database.sql("""
				insert into series (id, owner_id, name, settings, rule, opens_before, late_start, wait_for_previous, state,
				    after, created_at, changed_at)
				values (:id, :ownerId, :name, cast(:settings as jsonb), cast(:rule as jsonb), :opensBefore, :lateStart,
				    :waitForPrevious, :state, :after, :createdAt, :changedAt)
				on conflict (id) do update set name = excluded.name, settings = excluded.settings, rule = excluded.rule,
				    opens_before = excluded.opens_before, late_start = excluded.late_start,
				    wait_for_previous = excluded.wait_for_previous, state = excluded.state, after = excluded.after,
				    changed_at = excluded.changed_at, owner_id = excluded.owner_id
				""")
			.bind("id", series.id())
			.bind("name", series.name())
			.bind("settings", json.writeValueAsString(series.settings()))
			.bind("rule", json.writeValueAsString(series.rule()))
			.bind("opensBefore", series.opensBeforeMinutes())
			.bind("lateStart", series.lateStartMinutes())
			.bind("waitForPrevious", series.waitForPrevious())
			.bind("state", series.state().value())
			.bind("after", series.after())
			.bind("createdAt", series.createdAt())
			.bind("changedAt", series.changedAt());
		return (series.ownerId() == null ? spec.bindNull("ownerId", UUID.class) : spec.bind("ownerId", series.ownerId()))
			.then();
	}

	private Mono<Void> saveDue(SeriesDue due) {
		var spec = database.sql("""
				insert into series_due (series_id, due, state, tournament_id, number)
				values (:series, :due, :state, :tournament, :number)
				on conflict (series_id, due) do update set state = excluded.state, tournament_id = excluded.tournament_id,
				    number = excluded.number
				""").bind("series", due.seriesId()).bind("due", due.due()).bind("state", due.state().value());
		spec = due.tournamentId() == null ? spec.bindNull("tournament", UUID.class) : spec.bind("tournament", due.tournamentId());
		return (due.number() == null ? spec.bindNull("number", Integer.class) : spec.bind("number", due.number())).then();
	}

	/** The start positions of a Swiss by position number, from 1 (F36). */
	private Mono<Void> savePositions(UUID id, List<StartPosition> positions) {
		return Flux.range(0, positions.size()).concatMap(index -> {
			StartPosition position = positions.get(index);
			var spec = database.sql("""
					insert into tournament_position (tournament_id, number, fen, opening)
					values (:id, :number, :fen, cast(:opening as jsonb))
					on conflict (tournament_id, number) do nothing
					""").bind("id", id).bind("number", index + 1).bind("fen", position.fen());
			return text(spec, "opening", position.opening() == null ? null : json.writeValueAsString(position.opening()))
				.then();
		}).then();
	}

	private Mono<Void> saveEntry(UUID id, Entry entry) {
		var spec = database.sql("""
				insert into tournament_entry (tournament_id, entrant, client, engine, engine_id_name, number, status,
				    withdrawn_reason, withdrawn_at, entered_at, slot, auto, display_name, seed)
				values (:id, :entrant, :client, :engine, :engineIdName, :number, :status, :withdrawnReason, :withdrawnAt,
				    :enteredAt, :slot, :auto, :displayName, :seed)
				on conflict (tournament_id, entrant) do update set status = excluded.status,
				    withdrawn_reason = excluded.withdrawn_reason, withdrawn_at = excluded.withdrawn_at,
				    display_name = excluded.display_name, seed = excluded.seed
				""")
			.bind("id", id)
			.bind("entrant", entry.id())
			.bind("client", entry.client())
			.bind("number", entry.number())
			.bind("status", entry.status().value())
			.bind("enteredAt", entry.enteredAt())
			.bind("auto", entry.auto());
		spec = text(spec, "engine", entry.engine());
		spec = text(spec, "engineIdName", entry.engineIdName());
		spec = text(spec, "displayName", entry.displayName());
		spec = text(spec, "withdrawnReason", entry.withdrawnReason());
		spec = instant(spec, "withdrawnAt", entry.withdrawnAt());
		spec = text(spec, "slot", entry.slot());
		spec = entry.seed() == null ? spec.bindNull("seed", Short.class) : spec.bind("seed", entry.seed().shortValue());
		return spec.then();
	}

	private Mono<Void> bindEntry(UUID id, String former, Entry entry) {
		Mono<Void> bound = database
			.sql("""
					update tournament_entry set engine = :engine, entrant = :entrant, display_name = :displayName
					where tournament_id = :id and entrant = :former
					""")
			.bind("engine", entry.engine())
			.bind("displayName", entry.shownName())
			.bind("entrant", entry.id())
			.bind("id", id)
			.bind("former", former)
			.then();
		Mono<Void> white = database
			.sql("update tournament_game set white = :entrant where tournament_id = :id and white = :former")
			.bind("entrant", entry.id())
			.bind("id", id)
			.bind("former", former)
			.then();
		Mono<Void> black = database
			.sql("update tournament_game set black = :entrant where tournament_id = :id and black = :former")
			.bind("entrant", entry.id())
			.bind("id", id)
			.bind("former", former)
			.then();
		return bound.then(white).then(black);
	}

	private Mono<Void> savePairing(UUID id, Pairing pairing) {
		var spec = database.sql("""
				insert into tournament_game (tournament_id, round, board, game, white, black, start_fen, status, outcome,
				    termination, game_id, resume_fen, resume_white_ms, resume_black_ms, interrupted_by, interruption,
				    resume_ready, opening, resume_white_clock_moves, resume_black_clock_moves)
				values (:id, :round, :board, :game, :white, :black, :startFen, :status, :outcome, :termination, :gameId,
				    :resumeFen, :resumeWhiteMs, :resumeBlackMs, :interruptedBy, :interruption, :resumeReady,
				    cast(:opening as jsonb), :resumeWhiteClockMoves, :resumeBlackClockMoves)
				on conflict (tournament_id, round, board, game) do update set status = excluded.status,
				    outcome = excluded.outcome, termination = excluded.termination, game_id = excluded.game_id,
				    resume_fen = excluded.resume_fen, resume_white_ms = excluded.resume_white_ms,
				    resume_black_ms = excluded.resume_black_ms, interrupted_by = excluded.interrupted_by,
				    interruption = excluded.interruption, resume_ready = excluded.resume_ready,
				    resume_white_clock_moves = excluded.resume_white_clock_moves,
				    resume_black_clock_moves = excluded.resume_black_clock_moves
				""")
			.bind("id", id)
			.bind("round", pairing.round())
			.bind("board", pairing.board())
			.bind("game", pairing.game())
			.bind("startFen", pairing.startFen())
			.bind("status", pairing.status().value());
		spec = text(spec, "white", pairing.white());
		spec = text(spec, "black", pairing.black());
		spec = text(spec, "outcome", pairing.outcome() == null ? null : pairing.outcome().value());
		spec = text(spec, "termination", pairing.termination());
		spec = pairing.gameId() == null ? spec.bindNull("gameId", UUID.class) : spec.bind("gameId", pairing.gameId());
		Pairing.Resume resume = pairing.resume();
		spec = text(spec, "resumeFen", resume == null ? null : resume.fen());
		spec = number(spec, "resumeWhiteMs", resume == null ? null : resume.whiteMs());
		spec = number(spec, "resumeBlackMs", resume == null ? null : resume.blackMs());
		spec = text(spec, "interruptedBy", resume == null ? null : resume.by());
		spec = text(spec, "interruption", resume == null ? null : resume.reason());
		spec = spec.bind("resumeReady", resume != null && resume.ready());
		spec = integer(spec, "resumeWhiteClockMoves", resume == null ? null : resume.whiteClockMoves());
		spec = integer(spec, "resumeBlackClockMoves", resume == null ? null : resume.blackClockMoves());
		spec = text(spec, "opening", pairing.opening() == null ? null : json.writeValueAsString(pairing.opening()));
		return spec.then();
	}

	private static Entry entry(Readable row) {
		return new Entry(row.get("client", String.class), row.get("engine", String.class),
				row.get("engine_id_name", String.class),
				row.get("number", Integer.class), Entry.Status.of(row.get("status", String.class)),
				row.get("withdrawn_reason", String.class), row.get("withdrawn_at", Instant.class),
				row.get("entered_at", Instant.class), row.get("slot", String.class),
				row.get("auto", Boolean.class), row.get("display_name", String.class),
				row.get("seed", Short.class) == null ? null : row.get("seed", Short.class).intValue());
	}

	private Pairing pairing(Readable row) {
		String opening = row.get("opening", String.class);
		return new Pairing(row.get("round", Integer.class), row.get("board", Integer.class),
				row.get("game", Integer.class), row.get("white", String.class), row.get("black", String.class),
				row.get("start_fen", String.class), Pairing.Status.of(row.get("status", String.class)),
				Outcome.of(row.get("outcome", String.class)), row.get("termination", String.class),
				row.get("game_id", UUID.class), resume(row),
				opening == null ? null : json.readValue(opening, Opening.class));
	}

	private static Pairing.Resume resume(Readable row) {
		String fen = row.get("resume_fen", String.class);
		return fen == null ? null
				: new Pairing.Resume(fen, row.get("resume_white_ms", Long.class), row.get("resume_black_ms", Long.class),
						row.get("interrupted_by", String.class), row.get("interruption", String.class),
						Boolean.TRUE.equals(row.get("resume_ready", Boolean.class)),
						row.get("resume_white_clock_moves", Integer.class),
						row.get("resume_black_clock_moves", Integer.class));
	}

	private static DatabaseClient.GenericExecuteSpec integer(DatabaseClient.GenericExecuteSpec spec, String name,
			Integer value) {
		return value == null ? spec.bindNull(name, Integer.class) : spec.bind(name, value);
	}

	private static DatabaseClient.GenericExecuteSpec number(DatabaseClient.GenericExecuteSpec spec, String name,
			Long value) {
		return value == null ? spec.bindNull(name, Long.class) : spec.bind(name, value);
	}

	private static DatabaseClient.GenericExecuteSpec uuid(DatabaseClient.GenericExecuteSpec spec, String name,
			UUID value) {
		return value == null ? spec.bindNull(name, UUID.class) : spec.bind(name, value);
	}

	private static DatabaseClient.GenericExecuteSpec text(DatabaseClient.GenericExecuteSpec spec, String name,
			String value) {
		return value == null ? spec.bindNull(name, String.class) : spec.bind(name, value);
	}

	private static DatabaseClient.GenericExecuteSpec instant(DatabaseClient.GenericExecuteSpec spec, String name,
			Instant value) {
		return value == null ? spec.bindNull(name, Instant.class) : spec.bind(name, value);
	}

	private record Row(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
			Instant startedAt, Instant endedAt, UUID ownerId, String owner, Instant queuedAt,
			Tournament.QueueRefusal queueRefusal, UUID seriesId, String note, UUID rotationId) {
	}
}
