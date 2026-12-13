package ch.fahsel.bestnode.server.account;

import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.password.CompromisedPasswordDecision;
import org.springframework.security.authentication.password.ReactiveCompromisedPasswordChecker;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.authentication.password.HaveIBeenPwnedRestApiReactivePasswordChecker;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Password hashes: Argon2id through a {@link DelegatingPasswordEncoder}, so that each hash names its parameters
 * ({@code {argon2@v1}$argon2id$...}) and a hash with an older id is replaced at the next sign-in (F05). Hashing runs on
 * the bounded scheduler of {@link BlockingEdge}. New passwords are checked against the rules and, if switched on,
 * Have I Been Pwned (only 5 characters of a SHA-1 leave the server).
 */
@Component
class Passwords {

	private static final Logger LOG = LoggerFactory.getLogger(Passwords.class);

	/** The id of new hashes; a change of the parameters gets a new id. */
	static final String CURRENT = "argon2@v1";

	private final PasswordEncoder encoder;

	private final BlockingEdge edge;

	private final ReactiveCompromisedPasswordChecker compromised;

	private final Mono<String> decoy;

	Passwords(AccountProperties properties, BlockingEdge edge) {
		AccountProperties.Argon2 argon2 = properties.argon2();
		var delegating = new DelegatingPasswordEncoder(CURRENT,
				Map.of(CURRENT,
						new Argon2PasswordEncoder(argon2.saltLength(), argon2.hashLength(), argon2.parallelism(),
								argon2.memoryKib(), argon2.iterations()),
						// Spring's defaults, the id an older hash would carry; replaced at the next sign-in
						"argon2", Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
		delegating.setDefaultPasswordEncoderForMatches(new NeverMatches());
		this.encoder = delegating;
		this.edge = edge;
		this.compromised = properties.haveIBeenPwned() ? new HaveIBeenPwnedRestApiReactivePasswordChecker() : null;
		this.decoy = Mono.defer(() -> hash(Secrets.random())).cache();
	}

	PasswordEncoder encoder() {
		return encoder;
	}

	/**
	 * A hash of a random password, made once: an unknown login, a disabled user and an account without a password are
	 * checked against it, so that a sign-in costs one hash whatever the reason it fails, and its time tells nothing.
	 */
	Mono<String> decoy() {
		return decoy;
	}

	/** The hash of a new password. */
	Mono<String> hash(String password) {
		return edge.hash(() -> encoder.encode(password));
	}

	/** Whether a password matches a stored hash; never for an account without one. */
	Mono<Boolean> matches(String password, String hash) {
		return hash == null ? Mono.just(false) : edge.hash(() -> encoder.matches(password, hash));
	}

	/** Refuses a new password that breaks a rule or is known from a breach. */
	Mono<Void> check(String password, String username, String email) {
		return Mono.defer(() -> {
			var broken = PasswordRules.broken(password, username, email);
			if (broken.isPresent()) {
				return Mono.error(Refusal.invalid("password", broken.get()));
			}
			if (compromised == null) {
				return Mono.empty();
			}
			return compromised.check(password)
				.map(CompromisedPasswordDecision::isCompromised)
				.onErrorResume(error -> {
					LOG.warn("Have I Been Pwned could not be asked; the password is accepted unchecked: {}", error.getMessage());
					return Mono.just(false);
				})
				.flatMap(found -> found ? Mono.error(Refusal.invalid("password",
						"this password appears in known data breaches (Have I Been Pwned); choose another"))
						: Mono.empty());
		});
	}

	/** For accounts without a password, such as a bootstrap account before its reset. */
	private static final class NeverMatches implements PasswordEncoder {

		@Override
		public String encode(CharSequence rawPassword) {
			throw new UnsupportedOperationException("new hashes use " + CURRENT);
		}

		@Override
		public boolean matches(CharSequence rawPassword, String encodedPassword) {
			return false;
		}
	}
}
