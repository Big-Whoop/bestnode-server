package ch.fahsel.bestnode.server.link;

import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * The endpoint {@code /ws/client} and its frame limit; warns when no client could connect.
 */
@Configuration(proxyBeanMethods = false)
class LinkConfiguration implements WebFluxConfigurer {

	private static final Logger LOG = LoggerFactory.getLogger(LinkConfiguration.class);

	/** The path clients connect to. */
	static final String PATH = "/ws/client";

	private final LinkProperties properties;

	LinkConfiguration(LinkProperties properties, ClientsProperties clients) {
		this.properties = properties;
		if (!properties.open() && clients.clients().isEmpty()) {
			LOG.warn("No client can connect: bestnode.clients is empty and bestnode.link.open is false");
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
