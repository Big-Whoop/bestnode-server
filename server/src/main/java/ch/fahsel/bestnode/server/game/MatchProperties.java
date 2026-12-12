package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Notation;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * A match between two engines from the configuration; tournaments replace it in F05.
 *
 * @param enabled whether the match runs when the server starts
 * @param white the engine that has white in the first game
 * @param black the engine that has black in the first game
 * @param games the number of games; colours alternate
 * @param time each side's time per game
 * @param increment added after each move
 * @param startFen the start position, or {@code null} for the standard one
 */
@ConfigurationProperties("bestnode.match")
public record MatchProperties(@DefaultValue("false") boolean enabled, Entrant white, Entrant black,
		@DefaultValue("2") int games, @DefaultValue("60s") Duration time, @DefaultValue("1s") Duration increment,
		String startFen) {

	public MatchProperties {
		if (enabled) {
			if (white == null || black == null) {
				throw new IllegalArgumentException("bestnode.match.white and bestnode.match.black must be set");
			}
			white.check("bestnode.match.white");
			black.check("bestnode.match.black");
		}
		if (games < 1) {
			throw new IllegalArgumentException("bestnode.match.games must be at least 1");
		}
		if (!time.isPositive()) {
			throw new IllegalArgumentException("bestnode.match.time must be positive");
		}
		if (increment.isNegative()) {
			throw new IllegalArgumentException("bestnode.match.increment must not be negative");
		}
		if (startFen != null && startFen.isBlank()) {
			startFen = null;
		}
		if (startFen != null && !Notation.isFen(startFen)) {
			throw new IllegalArgumentException("bestnode.match.start-fen is not a valid FEN: " + startFen);
		}
	}

	/** The start position of every game. */
	public String startPosition() {
		return startFen == null ? Notation.START_FEN : startFen;
	}

	/**
	 * An engine of a client.
	 *
	 * @param client the client's name in {@code bestnode.clients}
	 * @param engine the engine's name in that client's configuration
	 */
	public record Entrant(String client, String engine) {

		void check(String property) {
			if (client == null || client.isBlank()) {
				throw new IllegalArgumentException(property + ".client must be set");
			}
			if (engine == null || engine.isBlank()) {
				throw new IllegalArgumentException(property + ".engine must be set");
			}
		}
	}
}
