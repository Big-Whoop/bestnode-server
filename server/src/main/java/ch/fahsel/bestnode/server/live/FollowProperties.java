package ch.fahsel.bestnode.server.live;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How a game waits for the spectators following into it (ADR 0025).
 *
 * @param maxWait the longest a game waits for them before its first {@code go}
 * @param poll how often a waiting game looks whether they are there
 * @param grace how long a viewer still counts after its last stream closed, so that opening the next game, which
 *     closes the streams of the last, does not lose it
 * @param maxViewers the most viewers kept at once
 */
@ConfigurationProperties("bestnode.live.follow")
public record FollowProperties(@DefaultValue("10s") Duration maxWait, @DefaultValue("200ms") Duration poll,
		@DefaultValue("5s") Duration grace, @DefaultValue("10000") int maxViewers) {

	public FollowProperties {
		if (maxWait.isNegative()) {
			throw new IllegalArgumentException("bestnode.live.follow.max-wait must not be negative");
		}
		if (!poll.isPositive()) {
			throw new IllegalArgumentException("bestnode.live.follow.poll must be positive");
		}
		if (grace.isNegative()) {
			throw new IllegalArgumentException("bestnode.live.follow.grace must not be negative");
		}
		if (maxViewers < 0) {
			throw new IllegalArgumentException("bestnode.live.follow.max-viewers must not be negative");
		}
	}
}
