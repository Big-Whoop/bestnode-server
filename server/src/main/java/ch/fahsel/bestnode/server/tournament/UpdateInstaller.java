package ch.fahsel.bestnode.server.tournament;

import java.util.Optional;
import reactor.core.publisher.Mono;

/**
 * How the server updates itself at step 5 of a scheduled update (F27, F28): implemented by the self-update, which
 * installs a release and hands over to the launcher, or stops the server for its operator to replace it.
 */
public interface UpdateInstaller {

	/**
	 * Gets the server version ready before an update to it can be scheduled: downloads and verifies its jar when the
	 * server updates itself (F28 §4.1). Emits the client version that release needs, if its manifest names one;
	 * empty without self-update.
	 *
	 * @throws UpdateRefusedException (as the error) when the version cannot be installed
	 */
	Mono<Optional<String>> prepare(String serverVersion);

	/** Why the update to this version was undone by the launcher (F28 §5), empty when it was not. */
	Mono<Optional<String>> undone(String serverVersion);

	/**
	 * Ends this server for its update, once the clients were told: installs the version and hands over to the
	 * launcher, or stops the server (exit code 0) when it does not update itself. Blocks; runs on a virtual thread.
	 */
	void stopFor(String serverVersion);

	/** Leaves this version out of early access until a newer release comes (F28 §7: Skip this version). */
	Mono<Void> skip(String serverVersion);

	/** The refusal of a version that cannot be installed, with the reason for the admin. */
	final class UpdateRefusedException extends RuntimeException {

		private static final long serialVersionUID = 1L;

		public UpdateRefusedException(String message) {
			super(message);
		}

		public UpdateRefusedException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
