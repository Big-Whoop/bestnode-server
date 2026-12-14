package ch.fahsel.bestnode.server.tablebase;

import java.time.Instant;
import java.util.Locale;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** The one row of {@code tablebase_download} (F32): the target an admin chose and the state of its download. */
@Component
public class TablebaseDownloadStore {

	private final DatabaseClient database;

	TablebaseDownloadStore(DatabaseClient database) {
		this.database = database;
	}

	/** The stored download; without a row, nothing was ever asked for. */
	Mono<Download> load() {
		return database.sql("select target, state, error, changed_at from tablebase_download where id = 1")
			.map(row -> new Download(row.get("target", Integer.class), State.of(row.get("state", String.class)),
					row.get("error", String.class), row.get("changed_at", Instant.class)))
			.one()
			.defaultIfEmpty(Download.NONE);
	}

	Mono<Void> save(Download download) {
		var spec = database.sql("""
				insert into tablebase_download (id, target, state, error, changed_at)
				values (1, :target, :state, :error, :changedAt)
				on conflict (id) do update set target = excluded.target, state = excluded.state, error = excluded.error,
				    changed_at = excluded.changed_at
				""")
			.bind("target", download.target())
			.bind("state", download.state().value())
			.bind("changedAt", download.changedAt());
		spec = download.error() == null ? spec.bindNull("error", String.class) : spec.bind("error", download.error());
		return spec.then();
	}

	/**
	 * Ends the download of a target as done or failed, unless an admin has paused it or chosen another target since:
	 * their word is the later one.
	 */
	Mono<Void> end(int target, State state, String error, Instant now) {
		var spec = database.sql("""
				update tablebase_download set state = :state, error = :error, changed_at = :changedAt
				where id = 1 and target = :target and state = 'downloading'
				""").bind("state", state.value()).bind("target", target).bind("changedAt", now);
		spec = error == null ? spec.bindNull("error", String.class) : spec.bind("error", error);
		return spec.then();
	}

	/** Where a download stands. */
	enum State {

		IDLE, DOWNLOADING, PAUSED, FAILED, DONE;

		String value() {
			return name().toLowerCase(Locale.ROOT);
		}

		static State of(String value) {
			return valueOf(value.toUpperCase(Locale.ROOT));
		}

	}

	/**
	 * @param target the level asked for: 0 for none, 5 or 6
	 * @param state where its download stands
	 * @param error why it failed, else {@code null}
	 * @param changedAt when the state last changed, {@code null} if nothing was ever asked for
	 */
	record Download(int target, State state, String error, Instant changedAt) {

		static final Download NONE = new Download(0, State.IDLE, null, null);
	}
}
