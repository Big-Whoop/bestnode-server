package ch.fahsel.bestnode.server.live;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How spectators are served.
 *
 * @param heartbeat the interval of the comment that keeps a stream open through proxies
 * @param subscriberBuffer the {@code move}, {@code clocks} and {@code gameEnded} events a spectator may lag
 *     behind before its stream is closed
 * @param finishedRetention how long a finished game stays in memory, until its store has certainly saved it
 * @param boardInterval the shortest time between two analysis updates of one game on the board stream (F26)
 * @param startWait how long a game's stream waits for a game that is neither running nor stored: a page that follows
 *     into a game may ask for it a moment before the game has started
 */
@ConfigurationProperties("bestnode.live")
public record LiveProperties(@DefaultValue("30s") Duration heartbeat, @DefaultValue("256") int subscriberBuffer,
		@DefaultValue("1m") Duration finishedRetention, @DefaultValue("1s") Duration boardInterval,
		@DefaultValue("5s") Duration startWait) {

	@ConstructorBinding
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
		if (!boardInterval.isPositive()) {
			throw new IllegalArgumentException("bestnode.live.board-interval must be positive");
		}
		if (startWait.isNegative()) {
			throw new IllegalArgumentException("bestnode.live.start-wait must not be negative");
		}
	}

	/** Spectators served with the default board interval and start wait. */
	public LiveProperties(Duration heartbeat, int subscriberBuffer, Duration finishedRetention) {
		this(heartbeat, subscriberBuffer, finishedRetention, Duration.ofSeconds(1));
	}

	/** Spectators served with the default start wait. */
	public LiveProperties(Duration heartbeat, int subscriberBuffer, Duration finishedRetention, Duration boardInterval) {
		this(heartbeat, subscriberBuffer, finishedRetention, boardInterval, Duration.ofSeconds(5));
	}
}
