package ch.fahsel.bestnode.server.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.ReactiveUserDetailsPasswordService;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.UUID;
import reactor.core.publisher.Mono;

/**
 * Users for Spring Security's authentication manager, by username or e-mail address; a hash with an older id is
 * replaced after a successful sign-in.
 */
@Component
class AccountDetailsService implements ReactiveUserDetailsService, ReactiveUserDetailsPasswordService {

	private static final Logger LOG = LoggerFactory.getLogger(AccountDetailsService.class);

	private final AccountStore store;

	private final Passwords passwords;

	AccountDetailsService(AccountStore store, Passwords passwords) {
		this.store = store;
		this.passwords = passwords;
	}

	/**
	 * The user of a login. An unknown login and an account without a password (also a closed one, F42) get a decoy
	 * with a hash no password matches, so that each failure costs one hash and the same 401. A blocked user is checked
	 * like any other: only a correct password learns that the account is blocked (F42).
	 */
	@Override
	public Mono<UserDetails> findByUsername(String login) {
		return store.userByLogin(login)
			.flatMap(user -> user.passwordHash() == null ? decoy(user.username())
					: Mono.<UserDetails>just(new AccountDetails(user)))
			.switchIfEmpty(Mono.defer(() -> decoy(login)));
	}

	private Mono<UserDetails> decoy(String login) {
		return passwords.decoy()
			.map(hash -> new AccountDetails(new AccountStore.StoredUser(UUID.randomUUID(), login, null, hash, null, false,
					Instant.EPOCH)));
	}

	@Override
	public Mono<UserDetails> updatePassword(UserDetails user, String newPassword) {
		AccountStore.StoredUser stored = ((AccountDetails) user).user();
		LOG.info("The password hash of {} is upgraded to {}", stored.username(), Passwords.CURRENT);
		return store.setPassword(stored.id(), newPassword)
			.thenReturn(new AccountDetails(new AccountStore.StoredUser(stored.id(), stored.username(), stored.email(),
					newPassword, stored.confirmedAt(), stored.disabled(), stored.createdAt(), stored.admin(), stored.mustSetUp())));
	}
}
