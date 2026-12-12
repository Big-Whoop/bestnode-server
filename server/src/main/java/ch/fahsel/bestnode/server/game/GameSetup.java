package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.TimeControl;
import java.util.UUID;

/**
 * What a game is, before it is played.
 *
 * @param id the game
 * @param round the game's number in its match, from 1
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 */
public record GameSetup(UUID id, int round, Player white, Player black, String startFen, TimeControl timeControl) {

	/** The engine playing {@code color}. */
	public Player player(Color color) {
		return color == Color.WHITE ? white : black;
	}
}
