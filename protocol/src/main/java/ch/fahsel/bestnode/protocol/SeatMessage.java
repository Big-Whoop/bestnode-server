package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * A message about one side of one game. A client may play both sides of a game, so a seat is the game and
 * the colour together.
 */
public sealed interface SeatMessage extends Message permits Assign, Ready, Go, Info, BestMove, Stop, Hold, End {

	/** The game. */
	UUID gameId();

	/** The side in that game. */
	Color color();
}
