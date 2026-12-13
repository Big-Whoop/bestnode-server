package ch.fahsel.bestnode.server.account;

import java.util.Locale;
import java.util.Optional;

/**
 * The rules for a new password (F05, Peter 2026-12-12): 12 to 128 characters with an upper-case letter, a
 * lower-case letter, a digit and another character, by Unicode category, and neither the username nor the e-mail
 * address in it. Have I Been Pwned is checked separately.
 */
final class PasswordRules {

	static final int MIN = 12;

	static final int MAX = 128;

	private PasswordRules() {
	}

	/** The first rule the password breaks, in words, or empty. */
	static Optional<String> broken(String password, String username, String email) {
		if (password == null || password.codePointCount(0, password.length()) < MIN) {
			return Optional.of("at least " + MIN + " characters");
		}
		if (password.codePointCount(0, password.length()) > MAX) {
			return Optional.of("at most " + MAX + " characters");
		}
		if (password.codePoints().noneMatch(Character::isUpperCase)) {
			return Optional.of("an upper-case letter");
		}
		if (password.codePoints().noneMatch(Character::isLowerCase)) {
			return Optional.of("a lower-case letter");
		}
		if (password.codePoints().noneMatch(Character::isDigit)) {
			return Optional.of("a digit");
		}
		if (password.codePoints().allMatch(Character::isLetterOrDigit)) {
			return Optional.of("a character that is neither a letter nor a digit");
		}
		String lower = password.toLowerCase(Locale.ROOT);
		if (username != null && !username.isEmpty() && lower.contains(username.toLowerCase(Locale.ROOT))) {
			return Optional.of("not the username");
		}
		if (email != null && !email.isEmpty() && lower.contains(email.toLowerCase(Locale.ROOT))) {
			return Optional.of("not the e-mail address");
		}
		return Optional.empty();
	}
}
