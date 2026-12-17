package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import io.r2dbc.spi.Readable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The frozen rankings of finished months, seasons and years in PostgreSQL (F51, ADR 0066): written once at a period's
 * end, never changed after.
 */
@Component
class PeriodStore {

	private final DatabaseClient database;

	private final TransactionalOperator transaction;

	PeriodStore(DatabaseClient database, ReactiveTransactionManager transactions) {
		this.database = database;
		this.transaction = transactions == null ? null : TransactionalOperator.create(transactions);
	}

	/** The keys of the frozen periods of a kind. */
	Flux<String> frozenKeys(Variant variant, Period.Kind kind) {
		return database.sql("select key from ranking_period where variant = :variant and kind = :kind")
			.bind("variant", name(variant))
			.bind("kind", kind.value())
			.map(row -> row.get("key", String.class))
			.all();
	}

	/**
	 * Freezes a finished period with its final ranking, unless it already is: its setups and users, with names,
	 * features and machines as they are now. A period frozen before is left as it is.
	 */
	Mono<Void> freeze(Variant variant, Period period, Rankings.Ranking ranking, Instant now) {
		List<Mono<Void>> writes = new ArrayList<>();
		for (int position = 0; position < ranking.setups().size(); position++) {
			writes.add(setupRow(variant, period, position, ranking.setups().get(position)));
		}
		for (Rankings.UserRow user : ranking.users()) {
			writes.add(userRow(variant, period, user));
		}
		Mono<Void> all = database.sql("""
				insert into ranking_period (variant, kind, key, starts_at, ends_at, frozen_at)
				values (:variant, :kind, :key, :from, :to, :now)
				on conflict do nothing
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.bind("from", period.start())
			.bind("to", period.end())
			.bind("now", now)
			.fetch()
			.rowsUpdated()
			.filter(inserted -> inserted > 0)
			.flatMap(inserted -> Flux.concat(writes).then());
		return transaction == null ? all : all.as(transaction::transactional);
	}

	private Mono<Void> setupRow(Variant variant, Period period, int position, Rankings.SetupRow row) {
		DatabaseClient.GenericExecuteSpec spec = database.sql("""
				insert into ranking_period_setup (variant, kind, key, position, place, setup, entrant, machine, version,
				    processor, threads, hash_mb, elo, error, games, score, provisional, connected, last_played,
				    display_name)
				values (:variant, :kind, :key, :position, :place, :setup, :entrant, :machine, :version, :processor,
				    :threads, :hashMb, :elo, :error, :games, :score, :provisional, :connected, :lastPlayed,
				    :displayName)
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.bind("position", position)
			.bind("setup", row.id())
			.bind("entrant", row.setup())
			.bind("games", row.games())
			.bind("score", row.score())
			.bind("provisional", row.provisional())
			.bind("connected", row.connected())
			.bind("lastPlayed", row.lastPlayed());
		spec = bind(spec, "place", row.place(), Integer.class);
		spec = bind(spec, "machine", row.machine(), String.class);
		spec = bind(spec, "version", row.version(), String.class);
		spec = bind(spec, "processor", row.processor(), String.class);
		spec = bind(spec, "threads", row.threads(), Long.class);
		spec = bind(spec, "hashMb", row.hashMb(), Long.class);
		spec = bind(spec, "elo", row.elo(), Double.class);
		spec = bind(spec, "error", row.eloError(), Double.class);
		spec = bind(spec, "displayName", row.displayName(), String.class);
		return spec.then();
	}

	private Mono<Void> userRow(Variant variant, Period period, Rankings.UserRow row) {
		DatabaseClient.GenericExecuteSpec spec = database.sql("""
				insert into ranking_period_user (variant, kind, key, place, user_name, setup, elo, error, provisional,
				    display_name)
				values (:variant, :kind, :key, :place, :user, :setup, :elo, :error, :provisional, :displayName)
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.bind("place", row.place())
			.bind("user", row.user())
			.bind("setup", row.setup())
			.bind("provisional", row.provisional());
		spec = bind(spec, "elo", row.elo(), Double.class);
		spec = bind(spec, "error", row.eloError(), Double.class);
		spec = bind(spec, "displayName", row.displayName(), String.class);
		return spec.then();
	}

	/** A frozen period's ranking, or empty when the period is not frozen. */
	Mono<Frozen> frozen(Variant variant, Period period) {
		return database.sql("""
				select frozen_at from ranking_period where variant = :variant and kind = :kind and key = :key
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.map(row -> row.get("frozen_at", Instant.class))
			.one()
			.flatMap(frozenAt -> Mono.zip(setups(variant, period).collectList(), users(variant, period).collectList())
				.map(rows -> new Frozen(period, frozenAt, rows.getT1(), rows.getT2())));
	}

	/**
	 * The frozen periods of a kind, newest first.
	 */
	Flux<Period> finished(Variant variant, Period.Kind kind) {
		return database.sql("""
				select key from ranking_period where variant = :variant and kind = :kind order by starts_at desc
				""")
			.bind("variant", name(variant))
			.bind("kind", kind.value())
			.map(row -> Period.of(kind, row.get("key", String.class)))
			.all();
	}

	private Flux<Rankings.SetupRow> setups(Variant variant, Period period) {
		return database.sql("""
				select * from ranking_period_setup where variant = :variant and kind = :kind and key = :key
				order by position
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.map(PeriodStore::setupRow)
			.all();
	}

	private static Rankings.SetupRow setupRow(Readable row) {
		String entrant = row.get("entrant", String.class);
		Rankings.Parts parts = Rankings.Parts.of(entrant);
		return new Rankings.SetupRow(row.get("place", Integer.class), row.get("setup", Long.class), entrant,
				parts.user(), parts.client(), parts.engine(), row.get("machine", String.class),
				row.get("version", String.class), row.get("processor", String.class), row.get("threads", Long.class),
				row.get("hash_mb", Long.class), row.get("elo", Double.class), row.get("error", Double.class),
				row.get("games", Integer.class), row.get("score", Double.class),
				Boolean.TRUE.equals(row.get("provisional", Boolean.class)),
				Boolean.TRUE.equals(row.get("connected", Boolean.class)), row.get("last_played", Instant.class),
				row.get("display_name", String.class));
	}

	private Flux<Rankings.UserRow> users(Variant variant, Period period) {
		return database.sql("""
				select * from ranking_period_user where variant = :variant and kind = :kind and key = :key
				order by place
				""")
			.bind("variant", name(variant))
			.bind("kind", period.kind().value())
			.bind("key", period.key())
			.map(row -> new Rankings.UserRow(row.get("place", Integer.class), row.get("user_name", String.class),
					row.get("setup", Long.class), row.get("elo", Double.class), row.get("error", Double.class),
					Boolean.TRUE.equals(row.get("provisional", Boolean.class)), row.get("display_name", String.class)))
			.all();
	}

	/** The finished periods in which a setup placed 1 to 3 among the listed setups, newest first. */
	Flux<Placed> podiums(Variant variant, long setup) {
		return database.sql("""
				select s.kind, s.key, s.place, s.elo, s.error, s.games from ranking_period_setup s
				join ranking_period p on p.variant = s.variant and p.kind = s.kind and p.key = s.key
				where s.variant = :variant and s.setup = :setup and s.place <= 3 and not s.provisional
				order by p.ends_at desc, s.kind
				""")
			.bind("variant", name(variant))
			.bind("setup", setup)
			.map(row -> new Placed(Period.of(Period.Kind.of(row.get("kind", String.class)), row.get("key", String.class)),
					row.get("place", Integer.class), row.get("elo", Double.class), row.get("error", Double.class),
					row.get("games", Integer.class)))
			.all();
	}

	/** Every period win of a variant: the setups placed first among the listed setups of a frozen period. */
	Flux<Win> wins(Variant variant) {
		return database.sql("""
				select s.setup, s.kind, s.key from ranking_period_setup s
				join ranking_period p on p.variant = s.variant and p.kind = s.kind and p.key = s.key
				where s.variant = :variant and s.place = 1 and not s.provisional
				order by p.ends_at desc, s.kind
				""")
			.bind("variant", name(variant))
			.map(row -> new Win(row.get("setup", Long.class),
					Period.of(Period.Kind.of(row.get("kind", String.class)), row.get("key", String.class))))
			.all();
	}

	private static <T> DatabaseClient.GenericExecuteSpec bind(DatabaseClient.GenericExecuteSpec spec, String name,
			T value, Class<T> type) {
		return value == null ? spec.bindNull(name, type) : spec.bind(name, value);
	}

	private static String name(Variant variant) {
		return variant == Variant.CHESS960 ? "chess960" : "standard";
	}

	/**
	 * A frozen period's final ranking.
	 *
	 * @param period the period
	 * @param frozenAt when it was frozen
	 * @param setups its setups, in the ranking's order
	 * @param users its users, best first
	 */
	record Frozen(Period period, Instant frozenAt, List<Rankings.SetupRow> setups, List<Rankings.UserRow> users) {
	}

	/**
	 * A setup's place in a frozen period.
	 *
	 * @param period the period
	 * @param place its place
	 * @param elo its rating in the period
	 * @param error half the width of its interval
	 * @param games its counted games in the period
	 */
	record Placed(Period period, int place, Double elo, Double error, int games) {
	}

	/**
	 * A setup's win of a period.
	 *
	 * @param setup the setup
	 * @param period the period it won
	 */
	record Win(long setup, Period period) {
	}
}
