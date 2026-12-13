package ch.fahsel.bestnode.server.tournament;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tournament limits.
 *
 * @param maxEntrants the upper bound of a tournament's {@code maxEntrants}, and of its entries
 * @param maxGames the most games one tournament may schedule, byes not counted (F17)
 * @param maxParallel the most games at once a tournament may allow each entry (F20)
 */
@ConfigurationProperties("bestnode.tournament")
public record TournamentProperties(@DefaultValue("64") int maxEntrants, @DefaultValue("10000") int maxGames,
		@DefaultValue("32") int maxParallel) {

	/** Properties with the default games per entry at once (F20). */
	public TournamentProperties(int maxEntrants, int maxGames) {
		this(maxEntrants, maxGames, 32);
	}

	/** Properties with the default games per tournament and per entry at once. */
	public TournamentProperties(int maxEntrants) {
		this(maxEntrants, 10_000);
	}

	@ConstructorBinding
	public TournamentProperties {
		if (maxEntrants < 2 || maxEntrants > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-entrants must be between 2 and 256");
		}
		if (maxGames < 1 || maxGames > 100_000) {
			throw new IllegalArgumentException("bestnode.tournament.max-games must be between 1 and 100000");
		}
		if (maxParallel < 1 || maxParallel > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-parallel must be between 1 and 256");
		}
	}
}
