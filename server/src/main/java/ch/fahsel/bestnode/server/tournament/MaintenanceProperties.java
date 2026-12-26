package ch.fahsel.bestnode.server.tournament;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code bestnode.maintenance}: how the machine's updater may ask for the pause (F53, ADR 0070).
 *
 * @param token the secret it sends with every request, at least 32 characters; without it the paths do not exist
 */
@ConfigurationProperties("bestnode.maintenance")
public record MaintenanceProperties(String token) {

	private static final int MIN_LENGTH = 32;

	public MaintenanceProperties {
		token = token == null || token.isBlank() ? null : token.strip();
		if (token != null && token.length() < MIN_LENGTH) {
			throw new IllegalArgumentException("bestnode.maintenance.token must have at least " + MIN_LENGTH + " characters");
		}
	}

	/** Never the token itself. */
	@Override
	public String toString() {
		return "MaintenanceProperties[token=" + (token == null ? "none" : "set") + "]";
	}
}
