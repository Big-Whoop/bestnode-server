package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The password rules and the hash (F05). */
class PasswordsTests {

	private static final Logger LOG = LoggerFactory.getLogger(PasswordsTests.class);

	@Test
	void namesTheFirstRuleAPasswordBreaks() {
		assertThat(PasswordRules.broken("Short-1a", "u", "e@x.org").orElseThrow().english()).endsWith("at least 12 characters");
		assertThat(PasswordRules.broken("x".repeat(129) + "A1-", "u", "e@x.org").orElseThrow().english()).endsWith("at most 128 characters");
		assertThat(PasswordRules.broken("lowercase-only-1", "u", "e@x.org").orElseThrow().english()).endsWith("an upper-case letter");
		assertThat(PasswordRules.broken("UPPERCASE-ONLY-1", "u", "e@x.org").orElseThrow().english()).endsWith("a lower-case letter");
		assertThat(PasswordRules.broken("No-Digits-Here!", "u", "e@x.org").orElseThrow().english()).endsWith("a digit");
		assertThat(PasswordRules.broken("NoOtherChar1234", "u", "e@x.org").orElseThrow().english())
			.endsWith("a character that is neither a letter nor a digit");
		assertThat(PasswordRules.broken("My-Peter-Is-9", "peter", "e@x.org").orElseThrow().english()).endsWith("may not contain the username");
		assertThat(PasswordRules.broken("x-E@X.org-Y1", "u", "e@x.org").orElseThrow().english()).endsWith("may not contain the e-mail address");
		// Unicode categories: Ä is an upper-case letter
		assertThat(PasswordRules.broken("Äpfel-und-birnen-7", "someone", "e@x.org")).isEmpty();
	}

	@Test
	void hashesWithArgon2idUnderTheCurrentIdWithinAReasonableTime() {
		var edge = new BlockingEdge();
		try {
			var passwords = new Passwords(new AccountProperties(false, List.of(), null, 20, false,
					new AccountProperties.Argon2(16, 32, 19456, 2, 1)), edge);
			passwords.hash("Correct-Horse-9").block(Duration.ofSeconds(10));
			long start = System.nanoTime();
			String hash = passwords.hash("Correct-Horse-9").block(Duration.ofSeconds(10));
			Duration took = Duration.ofNanos(System.nanoTime() - start);
			LOG.info("One Argon2id hash took {} ms (target 50 to 500 ms on the server)", took.toMillis());

			assertThat(hash).startsWith("{argon2@v1}$argon2id$v=19$m=19456,t=2,p=1$");
			assertThat(passwords.matches("Correct-Horse-9", hash).block()).isTrue();
			assertThat(passwords.matches("Correct-Horse-8", hash).block()).isFalse();
			assertThat(passwords.matches("Correct-Horse-9", null).block()).isFalse();
			assertThat(took).isLessThan(Duration.ofSeconds(5));
		}
		finally {
			edge.destroy();
		}
	}
}
