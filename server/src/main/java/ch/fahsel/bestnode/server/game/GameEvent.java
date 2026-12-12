package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import java.util.UUID;

/** What happens in a game, published on {@link GameEvents} for the spectators of F03. */
public sealed interface GameEvent {

	/** The game. */
	UUID gameId();

	/**
	 * Both seats were assigned.
	 *
	 * @param gameId the game
	 * @param white the engine with white
	 * @param black the engine with black
	 * @param startFen the start position
	 * @param timeControl the clock
	 */
	record GameStarted(UUID gameId, String white, String black, String startFen, TimeControl timeControl)
			implements GameEvent {
	}

	/**
	 * The arbiter accepted a move.
	 *
	 * @param gameId the game
	 * @param ply the number of moves played, this one included
	 * @param color the side that moved
	 * @param move the move in UCI notation
	 * @param whiteMs white's remaining time after the move
	 * @param blackMs black's remaining time after the move
	 * @param lagCreditMs the part of the measured time credited for the network
	 */
	record MoveMade(UUID gameId, int ply, Color color, String move, long whiteMs, long blackMs, long lagCreditMs)
			implements GameEvent {
	}

	/**
	 * An engine's search output, as the client sent it, after the server's checks.
	 *
	 * @param gameId the game
	 * @param info the output
	 */
	record InfoReceived(UUID gameId, Info info) implements GameEvent {
	}

	/**
	 * The game ended.
	 *
	 * @param gameId the game
	 * @param result the result, or {@code null} when the game does not count
	 * @param termination how it ended
	 * @param reason why, in words
	 */
	record GameEnded(UUID gameId, Result result, Termination termination, String reason) implements GameEvent {
	}
}
