package ch.fahsel.bestnode.server.tournament;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tournament limits.
 *
 * @param maxEntrants the upper bound of a tournament's {@code maxEntrants}, and of its entries
 * @param maxGames the most games one tournament may schedule, byes not counted (F17)
 */
@ConfigurationProperties("bestnode.tournament")
public record TournamentProperties(@DefaultValue("64") int maxEntrants, @DefaultValue("10000") int maxGames) {

	public TournamentProperties {
		if (maxEntrants < 2 || maxEntrants > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-entrants must be between 2 and 256");
		}
		if (maxGames < 1 || maxGames > 100_000) {
			throw new IllegalArgumentException("bestnode.tournament.max-games must be between 1 and 100000");
		}
	}
}
