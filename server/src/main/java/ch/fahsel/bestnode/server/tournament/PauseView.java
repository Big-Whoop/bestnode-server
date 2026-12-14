package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.List;

/**
 * A pause as the UI shows it (F24): a tournament's effective pause, or the site's.
 *
 * @param mode how it stops the tournament
 * @param scope {@code site} when the site's pause applies, else {@code tournament}
 * @param since when it was set
 * @param by who set it
 * @param reached whether the pause has taken effect: no game running after running games, every running game held
 *        after current moves
 * @param running the games still running, not held
 * @param held the games held
 * @param heldGames the labels of the held games, such as {@code 1.2.1}; empty in the site's pause
 */
public record PauseView(PauseMode mode, String scope, Instant since, String by, boolean reached, int running,
		int held, List<String> heldGames) {

	public PauseView {
		heldGames = heldGames == null ? List.of() : List.copyOf(heldGames);
	}
}
