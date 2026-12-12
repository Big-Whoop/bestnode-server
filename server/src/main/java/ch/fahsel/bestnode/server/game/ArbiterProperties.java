package ch.fahsel.bestnode.server.game;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the server arbitrates games.
 *
 * @param maxLagCompensation the most a move's time is reduced for the network
 * @param readyTimeout from {@code assign} to {@code ready}
 */
@ConfigurationProperties("bestnode.arbiter")
public record ArbiterProperties(@DefaultValue("1s") Duration maxLagCompensation,
		@DefaultValue("30s") Duration readyTimeout) {

	public ArbiterProperties {
		if (maxLagCompensation.isNegative()) {
			throw new IllegalArgumentException("bestnode.arbiter.max-lag-compensation must not be negative");
		}
		if (!readyTimeout.isPositive()) {
			throw new IllegalArgumentException("bestnode.arbiter.ready-timeout must be positive");
		}
	}
}
