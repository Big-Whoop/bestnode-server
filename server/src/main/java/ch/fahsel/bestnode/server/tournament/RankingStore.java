package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * What the rankings read and write in PostgreSQL (F18 part 2): rated games and their setups (F46), machines and daily
 * snapshots.
 */
@Component
class RankingStore {

	private static final String RATED_GAMES = """
			from tournament_game tg
			join tournament t on t.id = tg.tournament_id
			join game g on g.id = tg.game_id
			where tg.status = 'played' and tg.outcome in ('1-0', '0-1', '1/2-1/2')
			  and tg.white is not null and tg.black is not null
			  and t.settings ->> 'rated' = 'true'
			  and g.reason is distinct from 'not continued after an update'
			""";

	private final DatabaseClient database;

	RankingStore(DatabaseClient database) {
		this.database = database;
	}

	/**
	 * Changes whenever a rated game ends or a client's machine changes: the number of rated games and when the last
	 * one ended, and a digest of the machines.
	 */
	Mono<String> fingerprint() {
		return database.sql("""
				select count(*) as n, max(g.ended_at) as last,
				       (select md5(coalesce(string_agg(c.id::text || ':' || c.machine, ',' order by c.id), ''))
				        from client c where c.machine is not null) as machines,
				       (select count(*) from app_user u where u.closed_at is not null) as closed
				""" + RATED_GAMES)
			.map(row -> row.get("n", Long.class) + "@" + row.get("last", Instant.class) + "@"
					+ row.get("machines", String.class) + "@" + row.get("closed", Long.class))
			.one();
	}

	/** All counted games of rated tournaments of one variant, oldest first, each side with its setup (F46). */
	Flux<Rankings.RatedGame> games(Variant variant) {
		return database.sql("""
				select t.id, t.name, t.settings ->> 'visibility' as visibility, tg.round, tg.board, tg.game, tg.white,
				       tg.black, tg.outcome, g.ended_at, g.white_engine_id_name, g.black_engine_id_name,
				       g.white_display_name, g.black_display_name, g.white_setup, g.black_setup
				""" + RATED_GAMES + """
				  and coalesce(t.settings ->> 'variant', 'standard') = :variant
				  and g.white_setup is not null and g.black_setup is not null
				order by g.ended_at, g.id
				""")
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.map(row -> new Rankings.RatedGame(row.get("id", UUID.class), row.get("name", String.class),
					visibility(row.get("visibility", String.class)), row.get("round", Integer.class),
					row.get("board", Integer.class), row.get("game", Integer.class), row.get("white", String.class),
					row.get("black", String.class), Outcome.of(row.get("outcome", String.class)).whiteHalves(),
					row.get("ended_at", Instant.class), row.get("white_engine_id_name", String.class),
					row.get("black_engine_id_name", String.class), row.get("white_display_name", String.class),
					row.get("black_display_name", String.class), row.get("white_setup", Long.class),
					row.get("black_setup", Long.class)))
			.all();
	}

	/** The setup of an engine ({@code <user>/<client>/<engine key>}) whose game ended last, if it has one (F46). */
	Mono<Long> lastSetup(String entrant) {
		return database.sql("""
				select s.id from setup s
				where s.entrant = :entrant
				order by (select max(g.ended_at) from game g where g.white_setup = s.id or g.black_setup = s.id)
				    desc nulls last, s.id desc
				limit 1
				""")
			.bind("entrant", entrant)
			.map(row -> row.get("id", Long.class))
			.one();
	}

	/** Every setup with its features (F46). */
	Flux<Rankings.Setup> setups() {
		return database.sql("""
				select id, entrant, version, processor, threads, hash_mb, options_known from setup
				""")
			.map(row -> new Rankings.Setup(row.get("id", Long.class), row.get("entrant", String.class),
					row.get("version", String.class), row.get("processor", String.class),
					row.get("threads", Long.class), row.get("hash_mb", Long.class),
					Boolean.TRUE.equals(row.get("options_known", Boolean.class))))
			.all();
	}

	/**
	 * Gives every side of a counted game of a rated tournament that has none yet its setup (F46, ADR 0062), oldest game
	 * first, so that a setup with unknown values is completed by the first game that knows them.
	 */
	Mono<Void> assignSetups() {
		return database.sql("""
				select g.id, tg.white, tg.black, g.white_engine_id_name, g.black_engine_id_name,
				       g.white_features_known, g.white_processor, g.white_threads, g.white_hash_mb,
				       g.black_features_known, g.black_processor, g.black_threads, g.black_hash_mb,
				       g.white_setup, g.black_setup
				""" + RATED_GAMES + """
				  and (g.white_setup is null or g.black_setup is null)
				order by g.ended_at, g.id
				""")
			.map(row -> new Unassigned(row.get("id", UUID.class),
					side(row.get("white_setup", Long.class), row.get("white", String.class),
							row.get("white_engine_id_name", String.class), row.get("white_features_known", Boolean.class),
							row.get("white_processor", String.class), row.get("white_threads", Long.class),
							row.get("white_hash_mb", Long.class)),
					side(row.get("black_setup", Long.class), row.get("black", String.class),
							row.get("black_engine_id_name", String.class), row.get("black_features_known", Boolean.class),
							row.get("black_processor", String.class), row.get("black_threads", Long.class),
							row.get("black_hash_mb", Long.class))))
			.all()
			.collectList()
			.flatMapMany(Flux::fromIterable)
			.concatMap(game -> assign(game.id(), "white", game.white()).then(assign(game.id(), "black", game.black())))
			.then();
	}

	private static Side side(Long setup, String entrant, String version, Boolean known, String processor, Long threads,
			Long hashMb) {
		return setup != null ? null
				: new Side(entrant, version,
						Boolean.TRUE.equals(known) ? new SideFeatures(processor, threads, hashMb) : null);
	}

	private Mono<Void> assign(UUID game, String color, Side side) {
		if (side == null) {
			return Mono.empty();
		}
		return setupOf(side).flatMap(setup -> database
			.sql("update game set " + color + "_setup = :setup where id = :id")
			.bind("setup", setup)
			.bind("id", game)
			.then());
	}

	/**
	 * The setup of a side: the one with exactly its features; else one with unknown values that agrees with it on all
	 * it knows, completed with them; else a new one. A side whose features are unknown (an engine that was away) gets
	 * the setup of its engine and {@code id name} that played last, else one with nothing known.
	 */
	Mono<Long> setupOf(Side side) {
		if (side.features() == null) {
			DatabaseClient.GenericExecuteSpec latest = database.sql("""
					select s.id from setup s
					where s.entrant = :entrant and s.version is not distinct from :version
					order by (select max(g.ended_at) from game g where g.white_setup = s.id or g.black_setup = s.id)
					    desc nulls last, s.id desc
					limit 1
					""")
				.bind("entrant", side.entrant());
			latest = side.version() == null ? latest.bindNull("version", String.class)
					: latest.bind("version", side.version());
			return latest.map(row -> row.get("id", Long.class))
				.one()
				.switchIfEmpty(Mono.defer(() -> insert(side.entrant(), side.version(), null)));
		}
		return exact(side).switchIfEmpty(Mono.defer(() -> complete(side)))
			.switchIfEmpty(Mono.defer(() -> insert(side.entrant(), side.version(), side.features())));
	}

	private Mono<Long> exact(Side side) {
		SideFeatures features = side.features();
		return bindFeatures(database.sql("""
				select id from setup
				where entrant = :entrant and version is not distinct from :version and options_known
				  and processor_known = :processorKnown and processor is not distinct from :processor
				  and threads is not distinct from :threads and hash_mb is not distinct from :hashMb
				"""), side.entrant(), side.version(), features)
			.map(row -> row.get("id", Long.class))
			.one();
	}

	/** Completes the latest setup of the engine and version whose unknown values the side knows (F46). */
	private Mono<Long> complete(Side side) {
		SideFeatures features = side.features();
		return bindFeatures(database.sql("""
				update setup set
				    options_known = true, threads = :threads, hash_mb = :hashMb,
				    processor_known = processor_known or :processorKnown,
				    processor = case when processor_known then processor else :processor end
				where id = (
				    select id from setup
				    where entrant = :entrant and version is not distinct from :version
				      and (not options_known or (threads is not distinct from :threads
				                                 and hash_mb is not distinct from :hashMb))
				      and (not processor_known or processor is not distinct from :processor)
				      and (not options_known or (not processor_known and :processorKnown))
				    order by id desc
				    limit 1)
				returning id
				"""), side.entrant(), side.version(), features)
			.map(row -> row.get("id", Long.class))
			.one();
	}

	private Mono<Long> insert(String entrant, String version, SideFeatures features) {
		DatabaseClient.GenericExecuteSpec spec = database.sql("""
				insert into setup (entrant, version, processor_known, processor, options_known, threads, hash_mb)
				values (:entrant, :version, :processorKnown, :processor, :optionsKnown, :threads, :hashMb)
				returning id
				""")
			.bind("optionsKnown", features != null);
		return bindFeatures(spec, entrant, version, features == null ? new SideFeatures(null, null, null) : features)
			.map(row -> row.get("id", Long.class))
			.one();
	}

	private static DatabaseClient.GenericExecuteSpec bindFeatures(DatabaseClient.GenericExecuteSpec spec,
			String entrant, String version, SideFeatures features) {
		DatabaseClient.GenericExecuteSpec bound = spec.bind("entrant", entrant)
			.bind("processorKnown", features.processor() != null);
		bound = version == null ? bound.bindNull("version", String.class) : bound.bind("version", version);
		bound = features.processor() == null ? bound.bindNull("processor", String.class)
				: bound.bind("processor", features.processor());
		bound = features.threads() == null ? bound.bindNull("threads", Long.class)
				: bound.bind("threads", features.threads());
		return features.hashMb() == null ? bound.bindNull("hashMb", Long.class) : bound.bind("hashMb", features.hashMb());
	}

	/**
	 * A side of a game without a setup.
	 *
	 * @param entrant {@code <user>/<client>/<engine key>}
	 * @param version the engine's {@code id name}, or {@code null}
	 * @param features its processor, threads and hash, or {@code null} where unknown
	 */
	record Side(String entrant, String version, SideFeatures features) {
	}

	/**
	 * What a side ran with (F46).
	 *
	 * @param processor the processor, or {@code null} where unknown
	 * @param threads {@code Threads}, or {@code null} for none
	 * @param hashMb {@code Hash} in MB, or {@code null} for none
	 */
	record SideFeatures(String processor, Long threads, Long hashMb) {
	}

	private record Unassigned(UUID id, Side white, Side black) {
	}

	private static Visibility visibility(String value) {
		return switch (value == null ? "public" : value) {
			case "users" -> Visibility.USERS;
			case "participants" -> Visibility.PARTICIPANTS;
			default -> Visibility.PUBLIC;
		};
	}

	/** The machines of the clients that describe theirs: {@code <user>/<client>} to the text. */
	Flux<Machine> machines() {
		return database.sql("""
				select u.username, c.name, c.machine from client c join app_user u on u.id = c.user_id
				where c.machine is not null and c.machine <> ''
				""")
			.map(row -> new Machine(row.get("username", String.class) + "/" + row.get("name", String.class),
					row.get("machine", String.class)))
			.all();
	}

	/** The usernames of closed accounts, whose setups the rankings leave out (F42). */
	Flux<String> closedUsers() {
		return database.sql("""
				select username from app_user where closed_at is not null
				union select r.name from retired_username r join app_user u on u.id = r.user_id where u.closed_at is not null
				""")
			.map(row -> row.get("username", String.class))
			.all();
	}

	record Machine(String client, String text) {
	}

	/** Writes the day's snapshot of a listed setup, replacing one of the same day. */
	Mono<Void> snapshot(LocalDate day, Variant variant, Rankings.SetupRow row) {
		return database.sql("""
				insert into setup_rating (day, variant, setup, elo, error, games)
				values (:day, :variant, :setup, :elo, :error, :games)
				on conflict (variant, setup, day) do update set elo = excluded.elo, error = excluded.error,
				    games = excluded.games
				""")
			.bind("day", day)
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("setup", row.id())
			.bind("elo", row.elo())
			.bind("error", row.eloError())
			.bind("games", row.games())
			.then();
	}

	/**
	 * The listed setups' ratings on the last day with snapshots on or before {@code day}, best first; none before the
	 * first snapshot.
	 */
	Flux<PastRating> ratingsOn(Variant variant, LocalDate day) {
		return database.sql("""
				select day, setup, elo from setup_rating
				where variant = :variant
				  and day = (select max(day) from setup_rating where variant = :variant and day <= :day)
				order by elo desc, setup
				""")
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("day", day)
			.map(row -> new PastRating(row.get("day", LocalDate.class), row.get("setup", Long.class),
					row.get("elo", Double.class)))
			.all();
	}

	/**
	 * A listed setup's rating on an earlier day.
	 *
	 * @param day the day of the snapshot
	 * @param setup the setup (F46)
	 * @param elo its rating relative to that day's listed setups' mean
	 */
	record PastRating(LocalDate day, long setup, double elo) {
	}

	/** A setup's daily ratings, oldest first. */
	Flux<HistoryPoint> history(Variant variant, long setup) {
		return database.sql("""
				select day, elo, error, games from setup_rating where variant = :variant and setup = :setup
				order by day
				""")
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("setup", setup)
			.map(row -> new HistoryPoint(row.get("day", LocalDate.class), row.get("elo", Double.class),
					row.get("error", Double.class), row.get("games", Integer.class)))
			.all();
	}

	/**
	 * A setup's rating on one day.
	 *
	 * @param day the day
	 * @param elo its rating relative to the listed setups' mean
	 * @param error half the width of its 95 % interval
	 * @param games its counted games up to that day
	 */
	record HistoryPoint(LocalDate day, double elo, double error, int games) {
	}
}
