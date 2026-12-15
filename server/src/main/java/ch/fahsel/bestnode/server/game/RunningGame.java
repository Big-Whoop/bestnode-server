package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;
import java.util.List;

/**
 * A game as it was last written while it was played (F06): left behind when the server did not stop cleanly.
 *
 * @param setup what the game was, with recorded players
 * @param startedAt when it was assigned
 * @param fen the position after the last written move
 * @param whiteMs white's clock after it
 * @param blackMs black's clock after it
 * @param moves the moves written
 * @param heldSince when an admin's pause held the game, while it is held (F24), else {@code null}
 * @param pauses the earlier stretches in which the game was held (F24)
 * @param playStartedAt when its first clock started, or {@code null} before, and for games written before it was kept
 */
public record RunningGame(GameSetup setup, Instant startedAt, String fen, long whiteMs, long blackMs,
		List<PlayedMove> moves, Instant heldSince, List<GamePause> pauses, Instant playStartedAt) {

	public RunningGame {
		moves = List.copyOf(moves);
		pauses = pauses == null ? List.of() : List.copyOf(pauses);
	}

	/** A game written without the start of its first clock. */
	public RunningGame(GameSetup setup, Instant startedAt, String fen, long whiteMs, long blackMs,
			List<PlayedMove> moves, Instant heldSince, List<GamePause> pauses) {
		this(setup, startedAt, fen, whiteMs, blackMs, moves, heldSince, pauses, null);
	}

	/** A game that was not held, as before F24. */
	public RunningGame(GameSetup setup, Instant startedAt, String fen, long whiteMs, long blackMs,
			List<PlayedMove> moves) {
		this(setup, startedAt, fen, whiteMs, blackMs, moves, null, List.of());
	}

	/** Whether the game was held by an admin's pause when it was last written: it continues as the same game. */
	public boolean held() {
		return heldSince != null;
	}

	/** The game as interrupted by the server where it was last written, to be continued by a replacement game. */
	public FinishedGame interrupted(String reason, Instant now) {
		return new FinishedGame(setup, null, Termination.ABORTED, reason, moves, startedAt,
				now, true, new Interruption(fen, whiteMs, blackMs, null, clockMoves(Color.WHITE), clockMoves(Color.BLACK)),
				List.of(), false, playStartedAt);
	}

	/** The clock moves {@code color} had played where the game was written, the parts before included (F35). */
	int clockMoves(Color color) {
		Color mover = setup.startFen().split(" ")[1].equals("b") ? Color.BLACK : Color.WHITE;
		int count = setup.startClockMoves(color);
		for (PlayedMove move : moves) {
			if (mover == color && !move.book()) {
				count++;
			}
			mover = mover.opponent();
		}
		return count;
	}
}
