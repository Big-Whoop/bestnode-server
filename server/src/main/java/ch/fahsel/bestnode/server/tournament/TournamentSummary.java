package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A tournament in the list.
 *
 * @param id the tournament
 * @param settings its settings
 * @param status where it is
 * @param createdAt when it was created
 * @param startedAt when it started, or {@code null}
 * @param endedAt when it ended, or {@code null}
 * @param entries the number of active entries
 * @param gamesPlayed games played or forfeited
 * @param games games in the schedule, byes excluded
 * @param owner the owner's username, or {@code null} (F05)
 * @param invited whether the viewer has an empty user slot in it (F05)
 * @param challengers the challengers of a gauntlet (F17), entrants ({@link Entry#id()}) in entry order; empty
 *        otherwise
 * @param challengerNames the challengers' shown names ({@link Entry#shownName()}, F23), in the same order
 * @param pause the tournament's effective pause (F24), or {@code null}
 * @param queuePosition its place in its owner's queue (F33), 1 first; 0 when it is not queued
 */
public record TournamentSummary(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
		Instant startedAt, Instant endedAt, int entries, int gamesPlayed, int games, String owner, boolean invited,
		List<String> challengers, List<String> challengerNames, PauseView pause, int queuePosition, StartView start) {

	/** A summary whose challengers are shown by their entrants, as before F23. */
	public TournamentSummary(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
			Instant startedAt, Instant endedAt, int entries, int gamesPlayed, int games, String owner, boolean invited,
			List<String> challengers) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, gamesPlayed, games, owner, invited,
				challengers, challengers, null, 0, null);
	}
}
