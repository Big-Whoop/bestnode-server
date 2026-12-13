package ch.fahsel.bestnode.server.account;

import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** A request's account in Spring Security's context, with the session it came with ({@code null} in yolo mode). */
final class AccountAuthentication extends AbstractAuthenticationToken {

	private final Account account;

	private final UUID sessionId;

	AccountAuthentication(Account account, UUID sessionId) {
		super(account.admin() ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
				: List.of(new SimpleGrantedAuthority("ROLE_USER")));
		this.account = account;
		this.sessionId = sessionId;
		setAuthenticated(true);
	}

	@Override
	public Object getCredentials() {
		return null;
	}

	@Override
	public Account getPrincipal() {
		return account;
	}

	UUID sessionId() {
		return sessionId;
	}
}
