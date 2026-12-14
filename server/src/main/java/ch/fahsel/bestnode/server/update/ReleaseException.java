package ch.fahsel.bestnode.server.update;

/** Something about a release that cannot be used: its manifest, its jar, or the request for them (F28). */
class ReleaseException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	ReleaseException(String message) {
		super(message);
	}

	ReleaseException(String message, Throwable cause) {
		super(message, cause);
	}
}
