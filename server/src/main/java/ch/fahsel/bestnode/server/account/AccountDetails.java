package ch.fahsel.bestnode.server.account;

import java.util.Collection;
import java.util.List;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * A user as Spring Security's authentication manager checks it. Blocked users (F42) and unconfirmed ones fail only
 * after a correct password ({@link BlockedException}, {@link NotConfirmedException}), so that a wrong password gets
 * the same 401 as an unknown login.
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
		// checked after the password, by the post-authentication check
		return true;
	}
}
