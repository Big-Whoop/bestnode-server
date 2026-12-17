package ch.fahsel.bestnode.server.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

class ClientAddressesTests {

	private final ClientAddresses loopback = new ClientAddresses(new ProxyProperties(List.of("127.0.0.1", "::1")));

	@Test
	void aRequestFromTheProxyIsTheVisitorItForwards() {
		assertThat(loopback.of(from("127.0.0.1", "203.0.113.7"))).isEqualTo("203.0.113.7");
		assertThat(loopback.of(from("::1", "2001:db8::5"))).isEqualTo("2001:db8:0:0:0:0:0:5");
	}

	@Test
	void onlyTheRightmostEntryThatIsNoTrustedProxyCounts() {
		// A visitor may send their own header; the proxy appends the address it saw.
		assertThat(loopback.of(from("127.0.0.1", "10.9.9.9, 203.0.113.7"))).isEqualTo("203.0.113.7");
		assertThat(loopback.of(from("127.0.0.1", "203.0.113.7, 127.0.0.1"))).isEqualTo("203.0.113.7");
	}

	@Test
	void aRequestFromAnyoneElseIsItsOwnAddressWhateverItsHeaderSays() {
		assertThat(loopback.of(from("198.51.100.4", "203.0.113.7"))).isEqualTo("198.51.100.4");
	}

	@Test
	void withoutAUsableHeaderTheProxyItselfCounts() {
		assertThat(loopback.of(from("127.0.0.1", null))).isEqualTo("127.0.0.1");
		assertThat(loopback.of(from("127.0.0.1", "not-an-address"))).isEqualTo("127.0.0.1");
		assertThat(loopback.of(from("127.0.0.1", "example.org, 203.0.113.7"))).isEqualTo("203.0.113.7");
	}

	@Test
	void withNoTrustedProxyTheHeaderIsIgnored() {
		ClientAddresses none = new ClientAddresses(new ProxyProperties(List.of()));
		assertThat(none.of(from("127.0.0.1", "203.0.113.7"))).isEqualTo("127.0.0.1");
	}

	@Test
	void aTrustedProxyMustBeAnAddressNotAName() {
		assertThatThrownBy(() -> new ProxyProperties(List.of("proxy.example.org")))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("bestnode.proxy.trusted");
	}

	private static MockServerHttpRequest from(String remote, String forwarded) {
		MockServerHttpRequest.BaseBuilder<?> request = MockServerHttpRequest.post("/api/session")
			.remoteAddress(new InetSocketAddress(java.net.InetAddress.ofLiteral(remote), 40000));
		if (forwarded != null) {
			request.header("X-Forwarded-For", forwarded);
		}
		return request.build();
	}
}
