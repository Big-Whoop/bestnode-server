package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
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
 */
public record TournamentSummary(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
		Instant startedAt, Instant endedAt, int entries, int gamesPlayed, int games, String owner, boolean invited) {
}
