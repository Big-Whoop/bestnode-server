package ch.fahsel.bestnode.server.link;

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

/**
 * The endpoint {@code /ws/client} and its frame limit; {@code bestnode.clients} is checked to be gone (F05).
 */
@Configuration(proxyBeanMethods = false)
class LinkConfiguration implements WebFluxConfigurer {

	/** The path clients connect to. */
	static final String PATH = "/ws/client";

	private final LinkProperties properties;

	LinkConfiguration(LinkProperties properties, ClientsProperties retired) {
		this.properties = properties;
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
