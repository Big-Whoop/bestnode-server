package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Version;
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
 * @param minimumProtocol the oldest protocol a client may speak, such as {@code 0.15} (F27): an older client is refused
 *        with the reason, checks for an update and says so in its web UI. Never below 0.13, which brought the hard
 *        limits (F22); a server release raises it when its clients must follow.
 */
@ConfigurationProperties("bestnode.link")
public record LinkProperties(@DefaultValue("10s") Duration helloTimeout, @DefaultValue("5s") Duration pingInterval,
		@DefaultValue("5") int rttSamples, @DefaultValue("64KB") DataSize maxFrame,
		Boolean open, @DefaultValue("64") int maxEnginesPerClient, @DefaultValue("0.13") String minimumProtocol) {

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
		Version minimum = parse(minimumProtocol);
		if (minimum == null || minimum.major() != ProtocolVersion.MAJOR || minimum.minor() < Limits.SINCE_MINOR
				|| minimum.minor() > ProtocolVersion.MINOR) {
			throw new IllegalArgumentException("bestnode.link.minimum-protocol must be a version such as 0.15, from 0."
					+ Limits.SINCE_MINOR + " to " + ProtocolVersion.MAJOR + "." + ProtocolVersion.MINOR + ", not "
					+ minimumProtocol);
		}
		if (maxFrame.toBytes() < 1024 || maxFrame.toBytes() > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("bestnode.link.max-frame must be between 1KB and 2GB");
		}
	}

	/** The oldest protocol a client may speak. */
	public Version minimum() {
		return parse(minimumProtocol);
	}

	private static Version parse(String text) {
		if (text == null || !text.strip().matches("[0-9]{1,3}\\.[0-9]{1,3}")) {
			return null;
		}
		String[] parts = text.strip().split("\\.");
		return new Version(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
	}
}
