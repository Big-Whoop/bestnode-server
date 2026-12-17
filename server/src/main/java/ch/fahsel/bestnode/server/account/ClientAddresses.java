package ch.fahsel.bestnode.server.account;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;

/**
 * The address a request comes from, for the limits per address. Behind a trusted reverse proxy (such as Caddy on
 * the same machine) every request comes from the proxy, so its {@code X-Forwarded-For} header names the visitor:
 * read from the right, the first address that is not a trusted proxy. From anyone else the header is ignored.
 */
@Component
class ClientAddresses {

	static final String UNKNOWN = "unknown";

	private final Set<InetAddress> trusted;

	ClientAddresses(ProxyProperties properties) {
		this.trusted = properties.addresses();
	}

	/** The visitor's address as text, or {@code unknown}. */
	String of(ServerHttpRequest request) {
		InetSocketAddress remote = request.getRemoteAddress();
		if (remote == null || remote.getAddress() == null) {
			return UNKNOWN;
		}
		InetAddress address = remote.getAddress();
		if (!trusted.contains(address)) {
			return address.getHostAddress();
		}
		List<String> forwarded = request.getHeaders().getValuesAsList("X-Forwarded-For");
		for (int i = forwarded.size() - 1; i >= 0; i--) {
			InetAddress hop = parsed(forwarded.get(i));
			if (hop == null) {
				// Not an address: what stands left of it cannot be trusted either.
				return address.getHostAddress();
			}
			address = hop;
			if (!trusted.contains(hop)) {
				return hop.getHostAddress();
			}
		}
		return address.getHostAddress();
	}

	private static InetAddress parsed(String value) {
		String text = value.strip();
		if (text.startsWith("[") && text.endsWith("]")) {
			text = text.substring(1, text.length() - 1);
		}
		if (text.isEmpty()) {
			return null;
		}
		try {
			return InetAddress.ofLiteral(text);
		}
		catch (IllegalArgumentException notAnAddress) {
			return null;
		}
	}
}
