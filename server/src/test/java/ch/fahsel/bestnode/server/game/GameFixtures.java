package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import reactor.core.publisher.Mono;

/** Games and their events for the tests of other packages. */
public final class GameFixtures {

	private GameFixtures() {
	}

	/** Publishes an event as a running game would. */
	public static void publish(GameEvents events, GameEvent event) {
		events.publish(event);
	}

	/** Stores a finished game. */
	public static Mono<Void> save(GameStore store, FinishedGame game) {
		return store.save(game);
	}

	/** A game header between {@code w/one} and {@code b/two}, 60+1 from the start position. */
	public static GameHeader header(UUID id, Instant startedAt) {
		return new GameHeader(id, 1, new Competitor("w", "one", "one 1.0"), new Competitor("b", "two", "two 1.0"),
				Notation.START_FEN, new TimeControl(60_000, 1_000), startedAt);
	}

	/**
	 * A game of {@code tournament} between {@code white} and {@code black}, each {@code <client>/<engine>}; the
	 * replacement of {@code continues} when that is not null.
	 */
	public static GameSetup setup(UUID id, UUID tournament, String white, String black, UUID continues) {
		String[] w = white.split("/", 2);
		String[] b = black.split("/", 2);
		return new GameSetup(id, tournament, "Cup", "1.1.1", new TestPlayer(w[0], w[1]), new TestPlayer(b[0], b[1]),
				Notation.START_FEN, new TimeControl(60_000, 1_000), 1, false, null, null, continues);
	}

	/** A finished game with the given moves (UCI, SAN), each with 1 s charged and no analysis. */
	public static FinishedGame finished(UUID id, Instant startedAt, Result result, List<PlayedMove> moves) {
		var setup = new GameSetup(id, 1, new TestPlayer("w", "one"), new TestPlayer("b", "two"), Notation.START_FEN,
				new TimeControl(60_000, 1_000));
		return new FinishedGame(setup, result, Termination.NORMAL, "test", moves, startedAt, startedAt.plusSeconds(60),
				true);
	}
}
