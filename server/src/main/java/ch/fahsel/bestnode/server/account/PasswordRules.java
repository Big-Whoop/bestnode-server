package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.i18n.Text;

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

	/** The first rule the password breaks, as a sentence, or empty. */
	static Optional<Text> broken(String password, String username, String email) {
		if (password == null || password.codePointCount(0, password.length()) < MIN) {
			return Optional.of(Text.of("server.password.passwordNeedsAtLeast", "min", MIN));
		}
		if (password.codePointCount(0, password.length()) > MAX) {
			return Optional.of(Text.of("server.password.passwordMayHaveAt", "max", MAX));
		}
		if (password.codePoints().noneMatch(Character::isUpperCase)) {
			return Optional.of(Text.of("server.password.passwordNeedsUpperCase"));
		}
		if (password.codePoints().noneMatch(Character::isLowerCase)) {
			return Optional.of(Text.of("server.password.passwordNeedsLowerCase"));
		}
		if (password.codePoints().noneMatch(Character::isDigit)) {
			return Optional.of(Text.of("server.password.passwordNeedsDigit"));
		}
		if (password.codePoints().allMatch(Character::isLetterOrDigit)) {
			return Optional.of(Text.of("server.password.passwordNeedsCharacterThat"));
		}
		String lower = password.toLowerCase(Locale.ROOT);
		if (username != null && !username.isEmpty() && lower.contains(username.toLowerCase(Locale.ROOT))) {
			return Optional.of(Text.of("server.password.passwordMayNotContain"));
		}
		if (email != null && !email.isEmpty() && lower.contains(email.toLowerCase(Locale.ROOT))) {
			return Optional.of(Text.of("server.password.passwordMayNotContain2"));
		}
		return Optional.empty();
	}
}
