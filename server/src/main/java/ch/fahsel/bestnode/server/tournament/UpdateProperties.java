package ch.fahsel.bestnode.server.tournament;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code bestnode.update}: how updates hold the running games (F27, F53; ADR 0046, 0070).
 *
 * @param reconnectDelay after the server goes down, how long clients wait before they connect again
 * @param tick how often the server checks where an update stands
 * @param holdLimit how long an update waits for every running game to be held; then they go on without it
 * @param retryAfter how long after that it is tried again
 * @param returnLimit how long the tournaments wait for the clients to come back after an update
 * @param maintenanceLimit the longest pause an update of the machine may ask for at once
 */
@ConfigurationProperties("bestnode.update")
public record UpdateProperties(@DefaultValue("30s") Duration reconnectDelay, @DefaultValue("5s") Duration tick,
		@DefaultValue("60m") Duration holdLimit, @DefaultValue("6h") Duration retryAfter,
		@DefaultValue("10m") Duration returnLimit, @DefaultValue("2h") Duration maintenanceLimit) {

	/** The defaults of the spec. */
	public static final UpdateProperties DEFAULTS = new UpdateProperties(Duration.ofSeconds(30), Duration.ofSeconds(5),
			Duration.ofMinutes(60), Duration.ofHours(6), Duration.ofMinutes(10), Duration.ofHours(2));

	public UpdateProperties {
		if (reconnectDelay.isNegative()) {
			throw new IllegalArgumentException("bestnode.update.reconnect-delay must not be negative");
		}
		if (!tick.isPositive()) {
			throw new IllegalArgumentException("bestnode.update.tick must be positive");
		}
		if (!holdLimit.isPositive() || !retryAfter.isPositive() || !returnLimit.isPositive()
				|| !maintenanceLimit.isPositive()) {
			throw new IllegalArgumentException("bestnode.update.hold-limit, retry-after, return-limit and "
					+ "maintenance-limit must be positive");
		}
	}
}
