package ch.fahsel.bestnode.server.live;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How spectators are served.
 *
 * @param heartbeat the interval of the comment that keeps a stream open through proxies
 * @param subscriberBuffer the {@code move}, {@code clocks} and {@code gameEnded} events a spectator may lag
 *     behind before its stream is closed
 * @param finishedRetention how long a finished game stays in memory, until its store has certainly saved it
 */
@ConfigurationProperties("bestnode.live")
public record LiveProperties(@DefaultValue("30s") Duration heartbeat, @DefaultValue("256") int subscriberBuffer,
		@DefaultValue("1m") Duration finishedRetention) {

	public LiveProperties {
		if (!heartbeat.isPositive()) {
			throw new IllegalArgumentException("bestnode.live.heartbeat must be positive");
		}
		if (subscriberBuffer < 1) {
			throw new IllegalArgumentException("bestnode.live.subscriber-buffer must be at least 1");
		}
		if (finishedRetention.isNegative()) {
			throw new IllegalArgumentException("bestnode.live.finished-retention must not be negative");
		}
	}
}
