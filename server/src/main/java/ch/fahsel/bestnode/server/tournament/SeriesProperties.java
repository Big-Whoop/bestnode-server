package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Recurring tournaments (F34).
 *
 * @param maxPerUser how many active or paused series a user who is no admin may have, once an admin lets users
 *        create series; admins have no limit
 * @param tick how often the server looks for occurrences to open and tournaments to start; a start is at most this
 *        late
 */
@ConfigurationProperties("bestnode.series")
public record SeriesProperties(@DefaultValue("1") int maxPerUser, @DefaultValue("5s") Duration tick) {

	public SeriesProperties {
		if (maxPerUser < 0 || maxPerUser > 100) {
			throw new IllegalArgumentException("bestnode.series.max-per-user must be between 0 and 100");
		}
		if (tick.compareTo(Duration.ofSeconds(1)) < 0 || tick.compareTo(Duration.ofMinutes(1)) > 0) {
			throw new IllegalArgumentException("bestnode.series.tick must be between 1s and 1m");
		}
	}
}
