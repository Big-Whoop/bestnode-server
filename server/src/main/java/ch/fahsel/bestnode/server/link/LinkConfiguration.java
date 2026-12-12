package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.server.game.MatchProperties;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.HandlerMapping;
import org.springframework.web.reactive.config.WebFluxConfigurer;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.server.WebSocketService;
import org.springframework.web.reactive.socket.server.support.HandshakeWebSocketService;
import org.springframework.web.reactive.socket.server.upgrade.ReactorNettyRequestUpgradeStrategy;
import reactor.netty.http.server.WebsocketServerSpec;

/** The endpoint {@code /ws/client}, its frame limit, and the check that the match names configured clients. */
@Configuration(proxyBeanMethods = false)
class LinkConfiguration implements WebFluxConfigurer {

	/** The path clients connect to. */
	static final String PATH = "/ws/client";

	private final LinkProperties properties;

	LinkConfiguration(LinkProperties properties, ClientsProperties clients, MatchProperties match) {
		this.properties = properties;
		if (match.enabled()) {
			if (!clients.has(match.white().client())) {
				throw new IllegalStateException("bestnode.match.white.client '" + match.white().client()
						+ "' is not in bestnode.clients");
			}
			if (!clients.has(match.black().client())) {
				throw new IllegalStateException("bestnode.match.black.client '" + match.black().client()
						+ "' is not in bestnode.clients");
			}
		}
	}

	@Bean
	HandlerMapping clientSocketMapping(ClientSocketHandler handler) {
		return new SimpleUrlHandlerMapping(Map.of(PATH, handler), -1);
	}

	@Override
	public WebSocketService getWebSocketService() {
		int maxFrame = (int) properties.maxFrame().toBytes();
		return new HandshakeWebSocketService(new ReactorNettyRequestUpgradeStrategy(
				() -> WebsocketServerSpec.builder().maxFramePayloadLength(maxFrame)));
	}
}
