package ch.fahsel.bestnode.server.account;

import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * A request's account in Spring Security's context, with the session it came with ({@code null} in yolo mode). The
 * initial admin before its setup has only the role {@code SETUP} (F13).
 */
final class AccountAuthentication extends AbstractAuthenticationToken {

	private final Account account;

	private final UUID sessionId;

	private final boolean setupRequired;

	AccountAuthentication(Account account, UUID sessionId) {
		this(account, sessionId, false);
	}

	AccountAuthentication(Account account, UUID sessionId, boolean setupRequired) {
		super(setupRequired ? List.of(new SimpleGrantedAuthority("ROLE_SETUP"))
				: account.admin() ? List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"))
						: List.of(new SimpleGrantedAuthority("ROLE_USER")));
		this.account = account;
		this.sessionId = sessionId;
		this.setupRequired = setupRequired;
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

	/** Whether this is the initial admin before its setup, which may only set itself up (F13). */
	boolean setupRequired() {
		return setupRequired;
	}
}
