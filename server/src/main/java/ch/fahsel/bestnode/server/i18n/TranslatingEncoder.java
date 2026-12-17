package ch.fahsel.bestnode.server.i18n;

import java.util.HashMap;
import java.util.Map;
import org.springframework.core.ResolvableType;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.http.MediaType;
import org.springframework.http.codec.json.JacksonJsonEncoder;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.util.MimeType;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON encoder of the web layer, which writes a {@link Translatable} answer in the request's language (F48):
 * the first of its {@code Accept-Language} that has a language file, else English. The web UI sends its own
 * language, which is the account's setting or the browser's.
 */
final class TranslatingEncoder extends JacksonJsonEncoder {

	static final String LANGUAGE = TranslatingEncoder.class.getName() + ".language";

	TranslatingEncoder(JsonMapper mapper) {
		super(mapper);
	}

	@Override
	public Map<String, Object> getEncodeHints(ResolvableType actualType, ResolvableType elementType,
			MediaType mediaType, ServerHttpRequest request, ServerHttpResponse response) {
		var hints = new HashMap<>(super.getEncodeHints(actualType, elementType, mediaType, request, response));
		hints.put(LANGUAGE, Messages.BUNDLED.of(request));
		return hints;
	}

	@Override
	public DataBuffer encodeValue(Object value, DataBufferFactory bufferFactory, ResolvableType valueType,
			MimeType mimeType, Map<String, Object> hints) {
		if (value instanceof Translatable translatable && hints != null
				&& hints.get(LANGUAGE) instanceof String language) {
			return super.encodeValue(translatable.in(language), bufferFactory, valueType, mimeType, hints);
		}
		return super.encodeValue(value, bufferFactory, valueType, mimeType, hints);
	}
}
