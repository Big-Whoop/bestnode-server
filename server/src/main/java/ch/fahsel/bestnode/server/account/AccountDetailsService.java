package ch.fahsel.bestnode.server.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.userdetails.ReactiveUserDetailsPasswordService;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Users for Spring Security's authentication manager, by username or e-mail address; a hash with an older id is
 * replaced after a successful sign-in.
 */
@Component
class AccountDetailsService implements ReactiveUserDetailsService, ReactiveUserDetailsPasswordService {

	private static final Logger LOG = LoggerFactory.getLogger(AccountDetailsService.class);

	private final AccountStore store;

	AccountDetailsService(AccountStore store) {
		this.store = store;
	}

	@Override
	public Mono<UserDetails> findByUsername(String login) {
		return store.userByLogin(login).map(AccountDetails::new);
	}

	@Override
	public Mono<UserDetails> updatePassword(UserDetails user, String newPassword) {
		AccountStore.StoredUser stored = ((AccountDetails) user).user();
		LOG.info("The password hash of {} is upgraded to {}", stored.username(), Passwords.CURRENT);
		return store.setPassword(stored.id(), newPassword)
			.thenReturn(new AccountDetails(new AccountStore.StoredUser(stored.id(), stored.username(), stored.email(),
					newPassword, stored.confirmedAt(), stored.disabled(), stored.createdAt())));
	}
}
