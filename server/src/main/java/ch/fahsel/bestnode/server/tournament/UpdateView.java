package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The scheduled update as everyone may see it, {@code GET /api/site/update} (F27): {@code {"update": null}} when none
 * is scheduled and none ended within the last hour.
 *
 * @param update the update, or {@code null}
 */
public record UpdateView(Update update) {

	/**
	 * @param id the update
	 * @param state {@code scheduled}, {@code updating}, {@code done}, {@code failed}
	 * @param at T
	 * @param reconnectAt T + 2 minutes, when the clients connect again
	 * @param serverVersion the server version it installs, or {@code null}
	 * @param clientVersion the client version it needs, or {@code null}
	 * @param by who scheduled it
	 * @param marginMs the margin of every cutoff, in milliseconds
	 * @param outcome what happened, once it ended
	 * @param finishedAt when it ended
	 * @param cutoffs the tournaments that register or run, with their cutoffs, while it is scheduled
	 * @param earlyAccess whether early access started it (F28 §7): it installs once no game runs, {@code at} is an
	 *        estimate
	 * @param runningGames while early access waits, the games it waits for
	 */
	public record Update(UUID id, SiteUpdate.State state, Instant at, Instant reconnectAt, String serverVersion,
			String clientVersion, String by, long marginMs, String outcome, Instant finishedAt, List<Cutoff> cutoffs,
			boolean earlyAccess, long runningGames) {
	}

	/**
	 * When a tournament gets its last new game before an update.
	 *
	 * @param tournamentId the tournament
	 * @param name its name
	 * @param cutoff no new game from this moment until the update
	 * @param passed whether the cutoff has passed
	 * @param notStarted its games that have not started yet
	 */
	public record Cutoff(UUID tournamentId, String name, Instant cutoff, boolean passed, long notStarted) {
	}
}
