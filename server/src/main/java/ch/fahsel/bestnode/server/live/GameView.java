package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.GameHeader;
import java.util.List;

/**
 * A game with everything a spectator needs: {@code GET /api/games/{id}} and the {@code snapshot} event.
 *
 * @param header what the game is
 * @param status whether it is still being played
 * @param moves the moves so far, with their analysis
 * @param clocks the clocks now
 * @param analysis the side to move's live analysis, or {@code null}
 * @param ponder the other side's analysis while it ponders, or {@code null}
 * @param end how it ended, or {@code null} while it runs
 * @param away the sides whose client lost its connection, while the game waits for them (F06)
 * @param load how busy each side's machine is and was (F20)
 * @param held since when an admin's pause holds the game (F24), or {@code null}
 */
public record GameView(GameHeader header, GameStatus status, List<MoveView> moves, Clocks clocks, Analysis analysis,
		PonderView ponder, GameEnd end, List<AwayView> away, LoadView load, LiveGame.HeldView held) {

	public GameView {
		moves = List.copyOf(moves);
		away = away == null ? List.of() : List.copyOf(away);
		load = load == null ? LoadView.UNKNOWN : load;
	}

	/** A game that is not held, as before F24. */
	public GameView(GameHeader header, GameStatus status, List<MoveView> moves, Clocks clocks, Analysis analysis,
			PonderView ponder, GameEnd end, List<AwayView> away, LoadView load) {
		this(header, status, moves, clocks, analysis, ponder, end, away, load, null);
	}

	/** A game without its machine load, as before F20. */
	public GameView(GameHeader header, GameStatus status, List<MoveView> moves, Clocks clocks, Analysis analysis,
			PonderView ponder, GameEnd end, List<AwayView> away) {
		this(header, status, moves, clocks, analysis, ponder, end, away, null);
	}

	/** A game with no side away. */
	public GameView(GameHeader header, GameStatus status, List<MoveView> moves, Clocks clocks, Analysis analysis,
			PonderView ponder, GameEnd end) {
		this(header, status, moves, clocks, analysis, ponder, end, List.of());
	}
}
