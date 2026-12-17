package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import java.time.Instant;
import java.util.UUID;

/** What happens in a game, published on {@link GameEvents} for the spectators (F03). */
public sealed interface GameEvent {

	/** The game. */
	UUID gameId();

	/**
	 * Both seats were assigned.
	 *
	 * @param gameId the game
	 * @param header what the game is
	 * @param budgetMs each side's tolerance budget at the start (F12)
	 * @param whiteFeatures white's processor, threads and hash (F46), or {@code null} where unknown; not shown to
	 *        spectators, only used to find the side's setup in the rankings (F49)
	 * @param blackFeatures black's, as white's
	 */
	record GameStarted(UUID gameId, GameHeader header, long budgetMs, Features whiteFeatures,
			Features blackFeatures) implements GameEvent {

		public GameStarted(UUID gameId, GameHeader header, long budgetMs) {
			this(gameId, header, budgetMs, null, null);
		}

		public GameStarted(UUID gameId, GameHeader header) {
			this(gameId, header, 0);
		}
	}

	/**
	 * The first clock started: the engines were ready and the followers had come. The game's duration counts from
	 * here.
	 *
	 * @param gameId the game
	 * @param at when
	 */
	record PlayStarted(UUID gameId, Instant at) implements GameEvent {
	}

	/**
	 * The arbiter accepted a move.
	 *
	 * @param gameId the game
	 * @param ply the number of moves played, this one included
	 * @param color the side that moved
	 * @param move the move, with its SAN, times and the mover's analysis
	 * @param fen the position after the move
	 * @param whiteMs white's remaining time after the move
	 * @param blackMs black's remaining time after the move
	 * @param whiteBudgetMs white's tolerance budget after the move (F12)
	 * @param blackBudgetMs black's tolerance budget after the move
	 */
	record MoveMade(UUID gameId, int ply, Color color, PlayedMove move, String fen, long whiteMs, long blackMs,
			long whiteBudgetMs, long blackBudgetMs) implements GameEvent {

		public MoveMade(UUID gameId, int ply, Color color, PlayedMove move, String fen, long whiteMs, long blackMs) {
			this(gameId, ply, color, move, fen, whiteMs, blackMs, 0, 0);
		}
	}

	/**
	 * An engine's search output, as the client sent it, after the server's checks, and the analysis of the
	 * side to move that it changed.
	 *
	 * @param gameId the game
	 * @param info the output
	 * @param analysis the side to move's analysis of the current position, this output included
	 */
	record InfoReceived(UUID gameId, Info info, Analysis analysis) implements GameEvent {
	}

	/**
	 * Search output of the side that just moved, made while it ponders on its ponder move, after the server's
	 * checks.
	 *
	 * @param gameId the game
	 * @param color the pondering side
	 * @param ponderMove the move it ponders on, in UCI notation
	 * @param ponderSan the same move in SAN
	 * @param analysis its analysis of the position after the ponder move
	 */
	record PonderReceived(UUID gameId, Color color, String ponderMove, String ponderSan, Analysis analysis)
			implements GameEvent {
	}

	/**
	 * The game ended.
	 *
	 * @param gameId the game
	 * @param result the result, or {@code null} when the game does not count
	 * @param termination how it ended
	 * @param reason why, in words
	 * @param whiteMs white's remaining time at the end
	 * @param blackMs black's remaining time at the end
	 */
	record GameEnded(UUID gameId, Result result, Termination termination, String reason, long whiteMs, long blackMs)
			implements GameEvent {
	}

	/**
	 * A side's client is away, lost its connection or was away at the start; the game goes on and only the side's
	 * flag decides (F12).
	 *
	 * @param gameId the game
	 * @param color the side
	 */
	record SeatAway(UUID gameId, Color color) implements GameEvent {
	}

	/**
	 * The client of an absent side is back and its engine is ready.
	 *
	 * @param gameId the game
	 * @param color the side
	 */
	record SeatBack(UUID gameId, Color color) implements GameEvent {
	}

	/**
	 * The game was interrupted by the server; {@link GameEnded} follows. A replacement game continues from {@code interruption}.
	 *
	 * @param gameId the game
	 * @param interruption where it stopped
	 * @param reason why, in words
	 */
	record GameInterrupted(UUID gameId, Interruption interruption, String reason) implements GameEvent {
	}

	/**
	 * The machine load of the game's sides changed (F20).
	 *
	 * @param gameId the game
	 * @param now the load at this moment
	 * @param peak the highest load since the game started
	 */
	record LoadChanged(UUID gameId, MachineLoad now, MachineLoad peak) implements GameEvent {
	}

	/**
	 * An admin's pause holds the game (F24): the move under way was made, and no clock runs until it goes on.
	 *
	 * @param gameId the game
	 * @param since when it was held
	 */
	record GameHeld(UUID gameId, Instant since) implements GameEvent {
	}

	/**
	 * The held game goes on (F24): both engines are back and the side to move gets {@code go}.
	 *
	 * @param gameId the game
	 * @param pause the stretch it was held
	 */
	record GameResumed(UUID gameId, GamePause pause) implements GameEvent {
	}
}
