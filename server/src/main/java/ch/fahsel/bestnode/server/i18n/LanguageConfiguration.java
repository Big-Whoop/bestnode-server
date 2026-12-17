package ch.fahsel.bestnode.server.i18n;

import org.springframework.boot.http.codec.CodecCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

/** Puts the {@link TranslatingEncoder} in place of WebFlux's JSON encoder, with Spring Boot's mapper (F48). */
@Configuration(proxyBeanMethods = false)
class LanguageConfiguration {

	@Bean
	@Order(Ordered.LOWEST_PRECEDENCE)
	CodecCustomizer translatingEncoder(JsonMapper mapper) {
		return configurer -> configurer.defaultCodecs().jacksonJsonEncoder(new TranslatingEncoder(mapper));
	}
}
