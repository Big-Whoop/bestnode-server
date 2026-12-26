package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.Set;

/**
 * The server's own pause for an update (F53, ADR 0070): every running game is held after the move under way until the
 * update is done, as by an admin's site pause after current moves but apart from it. Stored until the clients had their
 * time to come back, so that it outlasts any number of restarts.
 *
 * @param kind what it is for
 * @param since when it began
 * @param until for {@link Kind#MAINTENANCE}, when it is lifted if nobody did; {@code null} for an update of the server
 * @param clients the clients connected when it began: the tournaments wait for them for a while afterwards
 * @param liftedAt when the games were let go on, or {@code null} while they are held
 */
record UpdateHold(Kind kind, Instant since, Instant until, Set<String> clients, Instant liftedAt) {

	UpdateHold {
		clients = Set.copyOf(clients);
	}

	/** Whether games are held for it now. */
	boolean active() {
		return liftedAt == null;
	}

	UpdateHold lifted(Instant now) {
		return new UpdateHold(kind, since, until, clients, now);
	}

	UpdateHold until(Instant moment) {
		return new UpdateHold(kind, since, moment, clients, liftedAt);
	}

	UpdateHold with(Set<String> connected) {
		return new UpdateHold(kind, since, until, connected, liftedAt);
	}

	/** What the pause is for. */
	enum Kind {

		/** A new version of the server (F27, F28). */
		UPDATE("update"),

		/** An update of the machine under the server: system, Java, database, proxy. */
		MAINTENANCE("maintenance");

		private final String value;

		Kind(String value) {
			this.value = value;
		}

		/** The value in JSON and in the database. */
		String value() {
			return value;
		}

		static Kind of(String value) {
			for (Kind kind : values()) {
				if (kind.value.equals(value)) {
					return kind;
				}
			}
			throw new IllegalStateException("unknown update hold in the database: " + value);
		}
	}
}
