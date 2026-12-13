package ch.fahsel.bestnode.server.account;

import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Accounts (F05).
 *
 * @param yolo the open mode: no sign-in, everyone and every client is the one built-in admin; refused on a
 *        database that has users
 * @param admins the e-mail addresses of the admins; a user with a confirmed address on the list is one
 * @param bootstrap the first account, created at start-up if missing, which gets a password-reset mail; or
 *        {@code null}
 * @param maxClients the most clients one user may have
 * @param haveIBeenPwned whether new passwords are checked against Have I Been Pwned
 * @param argon2 the parameters of new password hashes
 */
@ConfigurationProperties("bestnode.account")
public record AccountProperties(@DefaultValue("false") boolean yolo, List<String> admins, Bootstrap bootstrap,
		@DefaultValue("20") int maxClients, @DefaultValue("true") boolean haveIBeenPwned, @DefaultValue Argon2 argon2) {

	public AccountProperties {
		admins = admins == null ? List.of()
				: admins.stream().map(String::strip).filter(email -> !email.isEmpty())
					.map(email -> email.toLowerCase(Locale.ROOT)).toList();
		if (maxClients < 1) {
			throw new IllegalArgumentException("bestnode.account.max-clients must be at least 1");
		}
		if (bootstrap != null && (bootstrap.username() == null || bootstrap.username().isBlank()
				|| bootstrap.email() == null || bootstrap.email().isBlank())) {
			bootstrap = null;
		}
	}

	/** Whether a confirmed address belongs to an admin. */
	boolean admin(String email) {
		return email != null && admins.contains(email.toLowerCase(Locale.ROOT));
	}

	/**
	 * The first account.
	 *
	 * @param username its username
	 * @param email its e-mail address
	 */
	public record Bootstrap(String username, String email) {
	}

	/**
	 * Argon2id; the defaults are OWASP's minimum recommendation.
	 *
	 * @param saltLength bytes of salt
	 * @param hashLength bytes of hash
	 * @param memoryKib memory in KiB
	 * @param iterations passes over the memory
	 * @param parallelism lanes
	 */
	public record Argon2(@DefaultValue("16") int saltLength, @DefaultValue("32") int hashLength,
			@DefaultValue("19456") int memoryKib, @DefaultValue("2") int iterations, @DefaultValue("1") int parallelism) {
	}
}
