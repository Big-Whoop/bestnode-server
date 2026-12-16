package ch.fahsel.bestnode.server.live;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The online overview (F43).
 *
 * @param interval the shortest time between two states of the overview: changes in between are sent together
 * @param webPresence how long after their last request a signed-in user counts as having the site open
 * @param refresh how often the overview is built again without a change, so that web presence runs out
 */
@ConfigurationProperties("bestnode.online")
public record OnlineProperties(@DefaultValue("1s") Duration interval, @DefaultValue("5m") Duration webPresence,
		@DefaultValue("30s") Duration refresh) {

	@ConstructorBinding
	public OnlineProperties {
		if (!interval.isPositive()) {
			throw new IllegalArgumentException("bestnode.online.interval must be positive");
		}
		if (!webPresence.isPositive()) {
			throw new IllegalArgumentException("bestnode.online.web-presence must be positive");
		}
		if (!refresh.isPositive()) {
			throw new IllegalArgumentException("bestnode.online.refresh must be positive");
		}
	}
}
