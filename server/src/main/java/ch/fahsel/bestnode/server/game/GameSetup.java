package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.TimeControl;
import java.util.UUID;

/**
 * What a game is, before it is played.
 *
 * @param id the game
 * @param tournamentId the tournament the game belongs to, or {@code null}
 * @param event the PGN {@code Event}: the tournament's name, or {@code null} for a game of its own
 * @param round the PGN {@code Round}, such as {@code 3.2.1}
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 * @param multiPv the number of lines each engine searches and that are kept, 1 to 8
 * @param ponder whether the engines ponder
 */
public record GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
		String startFen, TimeControl timeControl, int multiPv, boolean ponder) {

	/** The most lines of analysis a game can have: the size of the UI's arrow palette. */
	public static final int MAX_MULTI_PV = 8;

	public GameSetup {
		if (multiPv < 1 || multiPv > MAX_MULTI_PV) {
			throw new IllegalArgumentException("multiPv must be between 1 and " + MAX_MULTI_PV + ": " + multiPv);
		}
	}

	/** A game outside a tournament, numbered {@code round}, with one line and without pondering. */
	public GameSetup(UUID id, int round, Player white, Player black, String startFen, TimeControl timeControl) {
		this(id, null, null, Integer.toString(round), white, black, startFen, timeControl, 1, false);
	}

	/** The engine playing {@code color}. */
	public Player player(Color color) {
		return color == Color.WHITE ? white : black;
	}
}
