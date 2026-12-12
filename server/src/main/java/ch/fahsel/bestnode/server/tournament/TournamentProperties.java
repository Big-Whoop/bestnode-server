package ch.fahsel.bestnode.server.tournament;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tournament limits.
 *
 * @param maxEntrants the upper bound of a tournament's {@code maxEntrants}, and of its entries
 */
@ConfigurationProperties("bestnode.tournament")
public record TournamentProperties(@DefaultValue("64") int maxEntrants) {

	public TournamentProperties {
		if (maxEntrants < 2 || maxEntrants > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-entrants must be between 2 and 256");
		}
	}
}
