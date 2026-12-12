package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.TimeControl;
import java.time.Instant;
import java.util.UUID;

/**
 * What a game is, for spectators: the same for a running and a stored game.
 *
 * @param id the game
 * @param round the game's number in its match, from 1
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 * @param startedAt when the game was assigned
 */
public record GameHeader(UUID id, int round, Competitor white, Competitor black, String startFen,
		TimeControl timeControl, Instant startedAt) {

	static GameHeader of(GameSetup setup, Instant startedAt) {
		return new GameHeader(setup.id(), setup.round(), Competitor.of(setup.white()), Competitor.of(setup.black()),
				setup.startFen(), setup.timeControl(), startedAt);
	}
}
