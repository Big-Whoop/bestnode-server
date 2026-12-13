package ch.fahsel.bestnode.server.tournament;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tournament limits.
 *
 * @param maxEntrants the upper bound of a tournament's {@code maxEntrants}, and of its entries
 * @param maxParallel the most games at once a tournament may allow each entry (F20)
 */
@ConfigurationProperties("bestnode.tournament")
public record TournamentProperties(@DefaultValue("64") int maxEntrants, @DefaultValue("32") int maxParallel) {

	/** Properties with the default games per entry at once (F20). */
	public TournamentProperties(int maxEntrants) {
		this(maxEntrants, 32);
	}

	@ConstructorBinding
	public TournamentProperties {
		if (maxParallel < 1 || maxParallel > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-parallel must be between 1 and 256");
		}
		if (maxEntrants < 2 || maxEntrants > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-entrants must be between 2 and 256");
		}
	}
}
