package ch.fahsel.bestnode.protocol;

/**
 * The first message of each side. The client signs in with its token; the server answers without one.
 *
 * @param protocol the protocol version the sender speaks
 * @param software name and version of the sending program, for logs
 * @param token the client's token; {@code null} from the server
 */
public record Hello(Version protocol, String software, String token) implements Message {

	@Override
	public String toString() {
		return "Hello[protocol=" + protocol + ", software=" + software + ", token=" + (token == null ? null : "***")
				+ "]";
	}
}
