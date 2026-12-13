package ch.fahsel.bestnode.server.account;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Usernames and e-mail addresses as the registration accepts them (F05). */
final class Usernames {

	private static final Pattern USERNAME = Pattern.compile("[a-z][a-z0-9_-]{2,31}");

	/** Simple on purpose: the confirmation mail proves the address. */
	private static final Pattern EMAIL = Pattern.compile("[^@\\s<>,;:\"()\\[\\]\\\\]{1,64}@[^@\\s<>,;:\"()\\[\\]\\\\]+\\.[^@\\s<>,;:\"()\\[\\]\\\\]+");

	private static final Set<String> RESERVED = Set.of("admin", "administrator", "api", "bestnode", "root", "system",
			"support", "yolo", "guest", "anonymous", "null", "owner", "moderator", "server", "client", "help", "info",
			"security", "postmaster", "webmaster", "noreply", "no-reply");

	private Usernames() {
	}

	/** Why a username cannot be registered, or empty. */
	static Optional<String> invalidUsername(String username) {
		if (username == null || !USERNAME.matcher(username).matches()) {
			return Optional.of("3 to 32 characters of a-z, 0-9, _ and -, starting with a letter");
		}
		if (RESERVED.contains(username)) {
			return Optional.of("this name is reserved");
		}
		return Optional.empty();
	}

	/** Whether an e-mail address looks like one; at most 254 characters. */
	static boolean validEmail(String email) {
		return email != null && email.length() <= 254 && EMAIL.matcher(email).matches();
	}

	static String normalEmail(String email) {
		return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}
}
