package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tournament defaults and limits.
 *
 * @param defaultAbsentTimeout the absence allowed when a tournament does not set its own
 * @param maxEntrants the upper bound of a tournament's {@code maxEntrants}, and of its entries
 */
@ConfigurationProperties("bestnode.tournament")
public record TournamentProperties(@DefaultValue("10m") Duration defaultAbsentTimeout,
		@DefaultValue("64") int maxEntrants) {

	public TournamentProperties {
		if (defaultAbsentTimeout.toMillis() < TournamentSettings.MIN_ABSENT_MS
				|| defaultAbsentTimeout.toMillis() > TournamentSettings.MAX_ABSENT_MS) {
			throw new IllegalArgumentException("bestnode.tournament.default-absent-timeout must be between 1m and 24h");
		}
		if (maxEntrants < 2 || maxEntrants > 256) {
			throw new IllegalArgumentException("bestnode.tournament.max-entrants must be between 2 and 256");
		}
	}
}
