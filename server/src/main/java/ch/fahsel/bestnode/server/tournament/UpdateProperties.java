package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code bestnode.update}: the scheduled update of server and clients (F27, ADR 0046).
 *
 * @param margin what every cutoff keeps free before T, besides the time control's estimate
 * @param reconnectDelay after T, how long clients wait before they connect again
 * @param tick how often the server checks which clients became free while an update is scheduled
 */
@ConfigurationProperties("bestnode.update")
public record UpdateProperties(@DefaultValue("5m") Duration margin, @DefaultValue("2m") Duration reconnectDelay,
		@DefaultValue("5s") Duration tick) {

	/** The defaults of the spec. */
	public static final UpdateProperties DEFAULTS = new UpdateProperties(Duration.ofMinutes(5), Duration.ofMinutes(2),
			Duration.ofSeconds(5));

	public UpdateProperties {
		if (margin.isNegative()) {
			throw new IllegalArgumentException("bestnode.update.margin must not be negative");
		}
		if (reconnectDelay.isNegative()) {
			throw new IllegalArgumentException("bestnode.update.reconnect-delay must not be negative");
		}
		if (!tick.isPositive()) {
			throw new IllegalArgumentException("bestnode.update.tick must be positive");
		}
	}
}
