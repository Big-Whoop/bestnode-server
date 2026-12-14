package ch.fahsel.bestnode.server.tournament;

import java.util.UUID;

/**
 * A change of a tournament, for its spectators' stream.
 *
 * @param tournamentId the tournament
 * @param version the tournament's version after the change; a snapshot of a version includes every event up to it
 * @param type the SSE event name, one of the constants
 * @param data the event's data, written as JSON
 */
public record TournamentEvent(UUID tournamentId, long version, String type, Object data) {

	/** An entry was added, removed or withdrawn, or its client connected or disconnected: an {@link EntryView}. */
	public static final String ENTRY = "entry";

	/** The settings changed while registering: the {@link TournamentSettings}. */
	public static final String SETTINGS = "settings";

	/** The tournament started, finished or was cancelled: a {@link StatusView}. */
	public static final String STATUS = "status";

	/** The schedule at the start: every {@link Pairing}. */
	public static final String PAIRING = "pairing";

	/** A game started: its {@link Pairing}. */
	public static final String GAME_STARTED = "gameStarted";

	/** A game ended, was forfeited or aborted: its {@link Pairing}. */
	public static final String RESULT = "result";

	/** The {@link Standings} after a result or a withdrawal. */
	public static final String STANDINGS = "standings";

	/** The users' requests for one more slot changed: every open {@link SlotRequest} (F05). */
	public static final String REQUESTS = "requests";

	/** The engines offered for free open slots at the start changed: every {@link Filler} (F30). */
	public static final String FILLERS = "fillers";

	/** The tournament was deleted; the data is its id. */
	public static final String DELETED = "deleted";

	/** The engines that would join by themselves if the tournament started now (F21): a list of {@link Candidate}. */
	public static final String CANDIDATES = "candidates";

	/** The tournament's pause and the held games that wait for their engines (F24): {@code PauseState}. */
	public static final String PAUSE = "pause";
}
