package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A series as its page shows it (F34).
 *
 * @param id the series
 * @param name its name
 * @param owner its owner's username, or {@code null} in yolo mode
 * @param state active, paused or ended
 * @param settings the template
 * @param rule when it has occurrences
 * @param opensBeforeMinutes how long before each start it opens
 * @param lateStartMinutes how long after its due time an occurrence may still start
 * @param waitForPrevious whether an occurrence waits for the previous one to end
 * @param createdAt when it was created
 * @param changedAt when it was last changed
 * @param nextStart the next start that is not skipped, or {@code null}
 * @param upcoming the next starts, the open occurrence first
 * @param occurrences what became of the past due times, newest first, at most 100
 * @param warning why nobody might join it by themselves, or {@code null}
 * @param rotation the rotation the series is a member of (F52), or {@code null}
 */
public record SeriesView(UUID id, String name, String owner, Series.State state, TournamentSettings settings,
		SeriesRule rule, int opensBeforeMinutes, int lateStartMinutes, boolean waitForPrevious, Instant createdAt,
		Instant changedAt, Instant nextStart, List<Upcoming> upcoming, List<Occurrence> occurrences, String warning,
		InRotation rotation) {

	/** The rotation that decides when the series plays (F52). */
	public record InRotation(UUID id, String name) {
	}

	/**
	 * A start ahead.
	 *
	 * @param due when it starts, or {@code null} while that depends on another tournament's end (F45)
	 * @param opensAt when it opens for entries
	 * @param skipped whether it is skipped
	 * @param tournamentId its tournament once it is open, else {@code null}
	 * @param name the name its tournament gets
	 * @param after the running tournament whose end it waits for in a back-to-back series (F45), or {@code null}; its
	 *        {@code due} is then {@code null}
	 */
	public record Upcoming(Instant due, Instant opensAt, boolean skipped, UUID tournamentId, String name, String after) {

		/** A start at a due time (F34). */
		public Upcoming(Instant due, Instant opensAt, boolean skipped, UUID tournamentId, String name) {
			this(due, opensAt, skipped, tournamentId, name, null);
		}
	}

	/**
	 * A due time that has come.
	 *
	 * @param due when it was due
	 * @param state opened, missed or skipped
	 * @param tournamentId its tournament, or {@code null}
	 * @param name its tournament's name, or {@code null}
	 * @param status its tournament's status, or {@code null}
	 * @param entries its tournament's active entries
	 * @param winner the first in its standings once finished, or {@code null}
	 * @param note why it was cancelled before its start, or {@code null}
	 * @param startedAt when its tournament started, or {@code null}
	 * @param endedAt when its tournament finished or was cancelled, or {@code null}
	 */
	public record Occurrence(Instant due, SeriesDue.State state, UUID tournamentId, String name, TournamentStatus status,
			int entries, String winner, String note, Instant startedAt, Instant endedAt) {
	}
}
