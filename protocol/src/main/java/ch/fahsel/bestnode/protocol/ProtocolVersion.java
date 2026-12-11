package ch.fahsel.bestnode.protocol;

/**
 * The version of the protocol between client and server. Both sides send it in their first message; a
 * server refuses a client whose major version differs. The messages themselves follow with F02.
 */
public final class ProtocolVersion {

	/** Raised for a change an older peer cannot read. */
	public static final int MAJOR = 0;

	/** Raised for an addition an older peer can ignore. */
	public static final int MINOR = 1;

	private ProtocolVersion() {
	}

	/** Whether a peer speaking this major version can talk to this side. */
	public static boolean isCompatible(int peerMajor) {
		return peerMajor == MAJOR;
	}
}
