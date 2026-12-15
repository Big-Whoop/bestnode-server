package ch.fahsel.bestnode.server.account;

import org.springframework.security.authentication.AccountStatusException;

/** A correct password of an account that an admin blocked (F42). */
final class BlockedException extends AccountStatusException {

	BlockedException() {
		super("the account is blocked");
	}
}
