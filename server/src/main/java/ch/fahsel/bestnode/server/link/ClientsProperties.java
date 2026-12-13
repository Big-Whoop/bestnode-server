package ch.fahsel.bestnode.server.link;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code bestnode.clients} of F02, which F05 replaced by the users' own clients: a configuration that still sets it
 * stops the server at start-up with a message that points to the account page.
 *
 * @param clients must be empty
 */
@ConfigurationProperties("bestnode")
public record ClientsProperties(List<Map<String, String>> clients) {

	public ClientsProperties {
		if (clients != null && !clients.isEmpty()) {
			throw new IllegalArgumentException("bestnode.clients is gone (F05): each user creates their clients and tokens "
					+ "on their account page, or connects a client with Connect in its web UI. Remove bestnode.clients.");
		}
	}
}
