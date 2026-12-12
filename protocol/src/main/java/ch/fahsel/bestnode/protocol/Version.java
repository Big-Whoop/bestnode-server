package ch.fahsel.bestnode.protocol;

/**
 * A protocol version as it travels in {@code hello}.
 *
 * @param major raised for a change an older peer cannot read
 * @param minor raised for an addition an older peer can ignore
 */
public record Version(int major, int minor) {

	/** The version this build speaks. */
	public static Version current() {
		return new Version(ProtocolVersion.MAJOR, ProtocolVersion.MINOR);
	}
}
