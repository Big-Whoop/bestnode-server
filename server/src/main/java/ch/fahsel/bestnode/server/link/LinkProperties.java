package ch.fahsel.bestnode.server.link;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * The WebSocket link to the clients.
 *
 * @param helloTimeout from the WebSocket opening to a valid {@code hello}
 * @param pingInterval how often the server pings each client
 * @param rttSamples how many of the latest round trips make the median
 * @param maxFrame the largest frame a client may send
 * @param open gone with F05, replaced by {@code bestnode.account.yolo}; a configuration that sets it does not start
 * @param maxEnginesPerClient the most engines one client may report
 * @param maxParallelPerEngine the most games one engine may say it plays at once (F20)
 */
@ConfigurationProperties("bestnode.link")
public record LinkProperties(@DefaultValue("10s") Duration helloTimeout, @DefaultValue("5s") Duration pingInterval,
		@DefaultValue("5") int rttSamples, @DefaultValue("64KB") DataSize maxFrame,
		Boolean open, @DefaultValue("64") int maxEnginesPerClient,
		@DefaultValue("" + LinkProperties.DEFAULT_MAX_PARALLEL) int maxParallelPerEngine) {

	/** The most games one engine may say it plays at once, unless configured otherwise (F20). */
	static final int DEFAULT_MAX_PARALLEL = 64;

	public LinkProperties {
		if (open != null) {
			throw new IllegalArgumentException("bestnode.link.open is gone (F05): bestnode.account.yolo opens the server "
					+ "to every client and browser. Remove bestnode.link.open.");
		}
		if (!helloTimeout.isPositive()) {
			throw new IllegalArgumentException("bestnode.link.hello-timeout must be positive");
		}
		if (!pingInterval.isPositive()) {
			throw new IllegalArgumentException("bestnode.link.ping-interval must be positive");
		}
		if (rttSamples < 1) {
			throw new IllegalArgumentException("bestnode.link.rtt-samples must be at least 1");
		}
		if (maxEnginesPerClient < 1) {
			throw new IllegalArgumentException("bestnode.link.max-engines-per-client must be at least 1");
		}
		if (maxParallelPerEngine < 1) {
			throw new IllegalArgumentException("bestnode.link.max-parallel-per-engine must be at least 1");
		}
		if (maxFrame.toBytes() < 1024 || maxFrame.toBytes() > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("bestnode.link.max-frame must be between 1KB and 2GB");
		}
	}
}
