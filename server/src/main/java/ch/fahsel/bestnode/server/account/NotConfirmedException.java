package ch.fahsel.bestnode.server.account;

import org.springframework.security.authentication.AccountStatusException;

/** A correct password of an account whose e-mail address is not confirmed yet. */
final class NotConfirmedException extends AccountStatusException {

	NotConfirmedException() {
		super("the e-mail address is not confirmed yet");
	}
}
