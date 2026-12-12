package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the server stops (F06).
 *
 * @param timeout how long interrupting and storing the running games may take; what is not written by then is
 *        continued from its last written move, as after a crash
 */
@ConfigurationProperties("bestnode.shutdown")
public record ShutdownProperties(@DefaultValue("10s") Duration timeout) {

	public ShutdownProperties {
		if (timeout.isNegative() || timeout.compareTo(Duration.ofMinutes(1)) > 0) {
			throw new IllegalArgumentException("bestnode.shutdown.timeout must be between 0 and 1m");
		}
	}
}
