package ch.fahsel.bestnode.protocol;

/**
 * The first message of each side. The client signs in with its token, or with only its name on a server
 * that is open; the server answers without either.
 *
 * @param protocol the protocol version the sender speaks
 * @param software name and version of the sending program, for logs
 * @param name the client's name, used on an open server without a token; {@code null} from the server
 * @param token the client's token; {@code null} from the server and on an open server
 */
public record Hello(Version protocol, String software, String name, String token) implements Message {

	@Override
	public String toString() {
		return "Hello[protocol=" + protocol + ", software=" + software + ", name=" + name + ", token=" + (token == null ? null : "***")
				+ "]";
	}
}
