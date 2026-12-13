package ch.fahsel.bestnode.protocol;

/**
 * The first message of each side. The client signs in with its token, or with only its name on a server in yolo
 * mode; the server answers with the name the client plays under.
 *
 * @param protocol the protocol version the sender speaks
 * @param software name and version of the sending program, for logs
 * @param name from the client: its name, used in yolo mode without a token and ignored with one; from the server
 *        (since 0.7, F05): the name the client plays under, {@code username/client}, such as {@code peter/laptop}
 * @param token the client's token; {@code null} from the server and in yolo mode
 */
public record Hello(Version protocol, String software, String name, String token) implements Message {

	@Override
	public String toString() {
		return "Hello[protocol=" + protocol + ", software=" + software + ", name=" + name + ", token=" + (token == null ? null : "***")
				+ "]";
	}
}
