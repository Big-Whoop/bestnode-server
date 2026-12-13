package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;

/**
 * An entry as spectators see it.
 *
 * @param id the entrant, {@code <client>/<engine>} ({@link Entry#id()}), which pairings and standings name
 * @param client the client's name
 * @param engine the engine's name in the client's configuration, or {@code null} for an entry from before F09
 *        that is not bound to an engine yet
 * @param number its order of entry
 * @param engineIdName the engine's {@code id name} at entry
 * @param status active, withdrawn, or {@code removed} in the event of an entry that is gone
 * @param withdrawnReason why it was withdrawn or removed, or {@code null}
 * @param withdrawnAt when, or {@code null}
 * @param connected whether its client is connected and announces its engine
 * @param absentSince since when it is absent while it has games to play, or {@code null}
 * @param slot the slot it fills: a slot's id, {@code open}, or {@code null} for an entry from before F05
 * @param maxParallel how many games it may play at once in this tournament (F20): the smaller of the tournament's
 *        and its engine's own cap; 1 while its engine is away
 * @param auto whether the engine joined by itself at the start (F21)
 */
public record EntryView(String id, String client, String engine, int number, String engineIdName, String status, String withdrawnReason,
		Instant withdrawnAt, boolean connected, Instant absentSince, String slot, int maxParallel, boolean auto) {

	/** An entry made by hand that plays one game at a time. */
	public EntryView(String id, String client, String engine, int number, String engineIdName, String status,
			String withdrawnReason, Instant withdrawnAt, boolean connected, Instant absentSince, String slot) {
		this(id, client, engine, number, engineIdName, status, withdrawnReason, withdrawnAt, connected, absentSince,
				slot, 1, false);
	}

	/** An entry made by hand. */
	public EntryView(String id, String client, String engine, int number, String engineIdName, String status,
			String withdrawnReason, Instant withdrawnAt, boolean connected, Instant absentSince, String slot,
			int maxParallel) {
		this(id, client, engine, number, engineIdName, status, withdrawnReason, withdrawnAt, connected, absentSince,
				slot, maxParallel, false);
	}

	static final String REMOVED = "removed";
}
