package ch.fahsel.bestnode.server.account;

import java.net.InetAddress;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The reverse proxies in front of the server, whose {@code X-Forwarded-For} header names the visitor's address
 * for the limits per address (sign-in, mails, client authorizations).
 *
 * @param trusted the proxies' addresses as IP literals; a request from any other address is taken by its own
 *        address and its header ignored, because a visitor can send any header. Default: the loopback addresses,
 *        for a proxy on the same machine.
 */
@ConfigurationProperties("bestnode.proxy")
public record ProxyProperties(@DefaultValue({ "127.0.0.1", "::1" }) List<String> trusted) {

	public ProxyProperties {
		trusted = trusted == null ? List.of() : List.copyOf(trusted);
		for (String address : trusted) {
			literal(address);
		}
	}

	/** The trusted addresses, parsed. */
	Set<InetAddress> addresses() {
		return trusted.stream().map(ProxyProperties::literal).collect(Collectors.toUnmodifiableSet());
	}

	private static InetAddress literal(String address) {
		try {
			return InetAddress.ofLiteral(address.strip());
		}
		catch (IllegalArgumentException error) {
			throw new IllegalArgumentException("bestnode.proxy.trusted must hold IP addresses, not " + address, error);
		}
	}
}
