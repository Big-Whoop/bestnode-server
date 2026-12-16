package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Lowering;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the tournaments hold of the engines at one moment, for the online overview (F43): the entries of running
 * tournaments that reserve room on their clients, those whose clients are away, and the entries of tournaments that
 * have not started.
 *
 * @param reservations the entries of running tournaments without a running game that keep one game's footprint on
 *        their connected clients (F22)
 * @param absences the active entries of running tournaments whose clients are away (F12)
 * @param entered the active entries of tournaments that register or are queued
 * @param used what the running games use of each connected client, as the scheduling pass counts it (F22)
 * @param limits the limits in force on each connected client, which it may have changed since it connected (F44)
 * @param lowerings the lowering pending on a connected client, by client (F44)
 */
public record Presence(List<Reservation> reservations, List<Absence> absences, List<Entered> entered,
		Map<String, Footprint> used, Map<String, Limits> limits, Map<String, Lowering> lowerings) {

	/** Nothing held, as before the director answered. */
	public static final Presence NONE = new Presence(List.of(), List.of(), List.of(), Map.of());

	/** Without limits changed while connected. */
	public Presence(List<Reservation> reservations, List<Absence> absences, List<Entered> entered,
			Map<String, Footprint> used) {
		this(reservations, absences, entered, used, Map.of(), Map.of());
	}

	/** A tournament as the overview names it. */
	public record Named(UUID id, String name) {
	}

	/**
	 * An entry that waits for its next game and keeps room for it on its client.
	 *
	 * @param waitsFor what its next game waits for: {@code next-round}, {@code pause}, {@code no-game-left},
	 *        {@code opponent-playing} or {@code room} (on its own or its opponent's client)
	 */
	public record Reservation(Named tournament, String client, String engine, Footprint footprint, String waitsFor) {
	}

	/**
	 * An entry whose client is away.
	 *
	 * @param engine the engine's key in its client's configuration
	 * @param shownName the name the engine is shown under (F23)
	 * @param since when the server noticed, or {@code null} when it was away from the start
	 * @param games the running games it plays without its client
	 */
	public record Absence(Named tournament, String client, String engine, String shownName, Instant since,
			List<UUID> games) {
	}

	/** An entry of a tournament that registers or is queued. */
	public record Entered(Named tournament, String client, String engine) {
	}
}
