package ch.fahsel.bestnode.server.account;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * A user as Spring Security's authentication manager checks it. Disabled users fail before the password is checked,
 * unconfirmed ones only after a correct password ({@link NotConfirmedException}).
 */
final class AccountDetails implements UserDetails {

	/** The password of an account without one; no encoder matches it. */
	private static final String NO_PASSWORD = "{none}";

	private final AccountStore.StoredUser user;

	AccountDetails(AccountStore.StoredUser user) {
		this.user = user;
	}

	AccountStore.StoredUser user() {
		return user;
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return List.of(new SimpleGrantedAuthority("ROLE_USER"));
	}

	@Override
	public String getPassword() {
		return user.passwordHash() == null ? NO_PASSWORD : user.passwordHash();
	}

	@Override
	public String getUsername() {
		return user.username();
	}

	@Override
	public boolean isEnabled() {
		return !user.disabled();
	}
}
