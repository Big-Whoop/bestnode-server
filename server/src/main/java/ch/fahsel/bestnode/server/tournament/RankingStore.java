package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** What the rankings read and write in PostgreSQL (F18 part 2): rated games, machines and daily snapshots. */
@Component
class RankingStore {

	private static final String RATED_GAMES = """
			from tournament_game tg
			join tournament t on t.id = tg.tournament_id
			join game g on g.id = tg.game_id
			where tg.status = 'played' and tg.outcome in ('1-0', '0-1', '1/2-1/2')
			  and tg.white is not null and tg.black is not null
			  and t.settings ->> 'rated' = 'true'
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

	/** The counted games of rated tournaments of one variant that ended from {@code from} to {@code to}. */
	Flux<Rankings.RatedGame> games(Variant variant, Instant from, Instant to) {
		return database.sql("""
				select t.id, t.name, t.settings ->> 'visibility' as visibility, tg.round, tg.board, tg.game, tg.white,
				       tg.black, tg.outcome, g.ended_at, g.white_engine_id_name, g.black_engine_id_name,
				       g.white_display_name, g.black_display_name
				""" + RATED_GAMES + """
				  and coalesce(t.settings ->> 'variant', 'standard') = :variant
				  and g.ended_at >= :from and g.ended_at <= :to
				order by g.ended_at
				""")
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("from", from)
			.bind("to", to)
			.map(row -> new Rankings.RatedGame(row.get("id", UUID.class), row.get("name", String.class),
					visibility(row.get("visibility", String.class)), row.get("round", Integer.class),
					row.get("board", Integer.class), row.get("game", Integer.class), row.get("white", String.class),
					row.get("black", String.class), Outcome.of(row.get("outcome", String.class)).whiteHalves(),
					row.get("ended_at", Instant.class), row.get("white_engine_id_name", String.class),
					row.get("black_engine_id_name", String.class), row.get("white_display_name", String.class),
					row.get("black_display_name", String.class)))
			.all();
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
				insert into rating_snapshot (day, variant, setup, elo, error, games)
				values (:day, :variant, :setup, :elo, :error, :games)
				on conflict (variant, setup, day) do update set elo = excluded.elo, error = excluded.error,
				    games = excluded.games
				""")
			.bind("day", day)
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("setup", row.setup())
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
				select day, setup, elo from rating_snapshot
				where variant = :variant
				  and day = (select max(day) from rating_snapshot where variant = :variant and day <= :day)
				order by elo desc, setup
				""")
			.bind("variant", variant == Variant.CHESS960 ? "chess960" : "standard")
			.bind("day", day)
			.map(row -> new PastRating(row.get("day", LocalDate.class), row.get("setup", String.class),
					row.get("elo", Double.class)))
			.all();
	}

	/**
	 * A listed setup's rating on an earlier day.
	 *
	 * @param day the day of the snapshot
	 * @param setup the setup, {@code <user>/<client>/<engine>}
	 * @param elo its rating relative to that day's listed setups' mean
	 */
	record PastRating(LocalDate day, String setup, double elo) {
	}

	/** A setup's daily ratings, oldest first. */
	Flux<HistoryPoint> history(Variant variant, String setup) {
		return database.sql("""
				select day, elo, error, games from rating_snapshot where variant = :variant and setup = :setup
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
	 * @param games its counted games in the window that day
	 */
	record HistoryPoint(LocalDate day, double elo, double error, int games) {
	}
}
