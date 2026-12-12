package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.TimeControl;
import java.time.Instant;
import java.util.UUID;

/**
 * What a game is, for spectators: the same for a running and a stored game.
 *
 * @param id the game
 * @param tournamentId the game's tournament, or {@code null}
 * @param event the tournament's name, or {@code null}
 * @param round the round label, such as {@code 3.2.1}
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 * @param startedAt when the game was assigned
 */
public record GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
		String startFen, TimeControl timeControl, Instant startedAt) {

	/** A header of a game outside a tournament. */
	public GameHeader(UUID id, int round, Competitor white, Competitor black, String startFen, TimeControl timeControl,
			Instant startedAt) {
		this(id, null, null, Integer.toString(round), white, black, startFen, timeControl, startedAt);
	}

	static GameHeader of(GameSetup setup, Instant startedAt) {
		return new GameHeader(setup.id(), setup.tournamentId(), setup.event(), setup.round(),
				Competitor.of(setup.white()), Competitor.of(setup.black()), setup.startFen(), setup.timeControl(),
				startedAt);
	}
}
