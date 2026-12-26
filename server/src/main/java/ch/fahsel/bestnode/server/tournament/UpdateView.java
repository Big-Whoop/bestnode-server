package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.UUID;

/**
 * The update as everyone may see it, {@code GET /api/site/update} (F27, F53): {@code {"update": null, "hold": null}}
 * when none is scheduled, none ended within the last hour and no games are held for one.
 *
 * @param update the update of the server, or {@code null}
 * @param hold the pause while the games are held for an update of the server or of its machine, or {@code null}
 */
public record UpdateView(Update update, Hold hold) {

	/**
	 * @param id the update
	 * @param state {@code scheduled}, {@code updating}, {@code done}, {@code failed}
	 * @param at T
	 * @param reconnectAt when the clients connect again
	 * @param serverVersion the server version it installs, or {@code null}
	 * @param clientVersion the client version it needs, or {@code null}
	 * @param by who scheduled it
	 * @param outcome what happened, once it ended
	 * @param finishedAt when it ended
	 * @param earlyAccess whether early access started it (F28 §7)
	 * @param waitingGames once it is due, the running games of clients too old for the new version, which play them to
	 *        their end first (F53)
	 */
	public record Update(UUID id, SiteUpdate.State state, Instant at, Instant reconnectAt, String serverVersion,
			String clientVersion, String by, String outcome, Instant finishedAt, boolean earlyAccess, long waitingGames) {
	}

	/**
	 * @param since when the pause began
	 * @param reached whether every running game is held
	 * @param held the games held
	 */
	public record Hold(Instant since, boolean reached, long held) {
	}
}
