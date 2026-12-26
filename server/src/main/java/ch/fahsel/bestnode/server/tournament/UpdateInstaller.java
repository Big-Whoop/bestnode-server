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
	 * server updates itself (F28 §4.1). Emits what that release needs of its clients, as its manifest names it;
	 * {@link Needs#UNKNOWN} without self-update.
	 *
	 * @throws UpdateRefusedException (as the error) when the version cannot be installed
	 */
	Mono<Needs> prepare(String serverVersion);

	/**
	 * What a server release needs of its clients, each {@code null} when unknown.
	 *
	 * @param client the client version it needs
	 * @param minimumProtocol the oldest protocol it accepts (F53)
	 */
	record Needs(String client, String minimumProtocol) {

		/** Nothing is known. */
		public static final Needs UNKNOWN = new Needs(null, null);
	}

	/**
	 * Completes once this server has proven that it starts, so that its launcher keeps it (F28 §5); a server the
	 * launcher may still undo lets no game go on that is held for the update (F53).
	 */
	Mono<Void> proven();

	/** Whether this server is that version or a newer one. */
	boolean runs(String serverVersion);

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
