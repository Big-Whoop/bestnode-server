package ch.fahsel.bestnode.server.tournament;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * An engine of a client entered in a tournament (ADR 0019).
 *
 * @param client the client's name
 * @param engine the engine's name in the client's configuration; {@code null} for an entry made before F09 that
 *        has not been bound to an engine yet
 * @param engineIdName the engine's {@code id name} when it entered, or {@code null}
 * @param number the order of entry, from 1; it decides the Berger number
 * @param status active or withdrawn
 * @param withdrawnReason why it was withdrawn, or {@code null}
 * @param withdrawnAt when, or {@code null}
 * @param enteredAt when it entered
 * @param slot the slot it fills: a slot's id, {@link #OPEN}, or {@code null} for an entry from before F05
 * @param auto whether the engine joined by itself at the start (F21)
 * @param displayName the name its engine is shown under, as its client announced it last while the tournament was
 *        open or running (F23); {@code null} only for an entry from before F09 that is not bound yet
 * @param seed its seed in a Swiss, 1 for the top (F36); {@code null} in other formats and before the start
 */
public record Entry(String client, String engine, String engineIdName, int number, Status status, String withdrawnReason,
		Instant withdrawnAt, Instant enteredAt, String slot, boolean auto, String displayName, Integer seed) {

	/** An entry without a seed, as before F36. */
	public Entry(String client, String engine, String engineIdName, int number, Status status, String withdrawnReason,
			Instant withdrawnAt, Instant enteredAt, String slot, boolean auto, String displayName) {
		this(client, engine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot, auto,
				displayName, null);
	}

	/** An entry shown by its engine's {@code id name}, as before F23. */
	public Entry(String client, String engine, String engineIdName, int number, Status status, String withdrawnReason,
			Instant withdrawnAt, Instant enteredAt, String slot, boolean auto) {
		this(client, engine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot, auto, null);
	}

	/** An entry made by hand. */
	public Entry(String client, String engine, String engineIdName, int number, Status status, String withdrawnReason,
			Instant withdrawnAt, Instant enteredAt, String slot) {
		this(client, engine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot, false);
	}

	/**
	 * The name to show (F23): its display name, else its engine's {@code id name}, else the engine's key, else the
	 * client for an entry not bound to an engine.
	 */
	public String shownName() {
		if (displayName != null && !displayName.isBlank()) {
			return displayName;
		}
		if (engineIdName != null && !engineIdName.isBlank()) {
			return engineIdName;
		}
		return engine == null ? client : engine;
	}

	/** The slot of an entry in one of the open slots. */
	public static final String OPEN = "open";

	/**
	 * The entrant: {@code <client>/<engine>}, or the client alone for an entry not bound to an engine. Pairings
	 * name their sides by it.
	 */
	public String id() {
		return id(client, engine);
	}

	static String id(String client, String engine) {
		return engine == null ? client : client + "/" + engine;
	}

	/** The user whose engine it is, or {@code null} for an entry from before F05. */
	String user() {
		return ch.fahsel.bestnode.server.account.Account.userOf(client);
	}

	boolean open() {
		return OPEN.equals(slot);
	}

	boolean active() {
		return status == Status.ACTIVE;
	}

	Entry withdrawn(String reason, Instant at) {
		return new Entry(client, engine, engineIdName, number, Status.WITHDRAWN, reason, at, enteredAt, slot, auto,
				displayName, seed);
	}

	Entry bound(String boundEngine, String boundDisplayName) {
		return new Entry(client, boundEngine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot,
				auto, boundDisplayName, seed);
	}

	/** The entry under the name its engine is now shown under (F23). */
	Entry renamed(String newDisplayName) {
		return new Entry(client, engine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot,
				auto, newDisplayName, seed);
	}

	/** The entry with its seed (F36). */
	Entry seeded(int newSeed) {
		return new Entry(client, engine, engineIdName, number, status, withdrawnReason, withdrawnAt, enteredAt, slot,
				auto, displayName, newSeed);
	}

	/** Whether the entry still plays. */
	public enum Status {

		@JsonProperty("active")
		ACTIVE("active"),

		@JsonProperty("withdrawn")
		WITHDRAWN("withdrawn");

		private final String value;

		Status(String value) {
			this.value = value;
		}

		/** The value in JSON and in the database. */
		public String value() {
			return value;
		}

		static Status of(String value) {
			return value.equals(ACTIVE.value) ? ACTIVE : WITHDRAWN;
		}
	}
}
