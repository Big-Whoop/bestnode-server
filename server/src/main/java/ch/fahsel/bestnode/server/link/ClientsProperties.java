package ch.fahsel.bestnode.server.link;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The clients that may connect, until F04 keeps them in the database.
 *
 * @param clients the clients, each with a unique name and token
 */
@ConfigurationProperties("bestnode")
public record ClientsProperties(List<Client> clients) {

	/** The shortest token accepted. */
	static final int MIN_TOKEN_LENGTH = 32;

	public ClientsProperties {
		clients = clients == null ? List.of() : List.copyOf(clients);
		Set<String> names = new HashSet<>();
		Set<String> tokens = new HashSet<>();
		for (int i = 0; i < clients.size(); i++) {
			Client client = clients.get(i);
			String property = "bestnode.clients[" + i + "]";
			if (client.name() == null || client.name().isBlank()) {
				throw new IllegalArgumentException(property + ".name must not be blank");
			}
			if (client.name().contains("/")) {
				throw new IllegalArgumentException(property + ".name '" + client.name() + "' must not contain /");
			}
			if (!names.add(client.name())) {
				throw new IllegalArgumentException(property + ".name '" + client.name() + "' is not unique");
			}
			if (client.token() == null || client.token().length() < MIN_TOKEN_LENGTH) {
				throw new IllegalArgumentException(
						property + ".token must have at least " + MIN_TOKEN_LENGTH + " characters");
			}
			if (!tokens.add(client.token())) {
				throw new IllegalArgumentException(property + ".token is not unique");
			}
		}
	}

	/** The client with this token; every configured token is compared in constant time. */
	Optional<String> clientWithToken(String token) {
		byte[] given = (token == null ? "" : token).getBytes(StandardCharsets.UTF_8);
		String found = null;
		for (Client client : clients) {
			if (MessageDigest.isEqual(client.token().getBytes(StandardCharsets.UTF_8), given)) {
				found = client.name();
			}
		}
		return Optional.ofNullable(found);
	}

	/** Whether a client of this name is configured. */
	boolean has(String name) {
		return clients.stream().anyMatch(client -> client.name().equals(name));
	}

	/**
	 * A client.
	 *
	 * @param name its name, used in logs, the match and PGN
	 * @param token its secret
	 */
	public record Client(String name, String token) {

		@Override
		public String toString() {
			return "Client[name=" + name + ", token=***]";
		}
	}
}
