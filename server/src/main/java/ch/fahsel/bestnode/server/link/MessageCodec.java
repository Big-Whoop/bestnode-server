package ch.fahsel.bestnode.server.link;

import ch.fahsel.bestnode.protocol.Message;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Messages to and from JSON. */
@Component
class MessageCodec {

	private final JsonMapper json;

	MessageCodec(JsonMapper json) {
		this.json = json;
	}

	String encode(Message message) {
		return json.writeValueAsString(message);
	}

	Message decode(String text) {
		try {
			Message message = json.readValue(text, Message.class);
			if (message == null) {
				throw new LinkRefusal(LinkRefusal.MALFORMED, "empty message");
			}
			return message;
		}
		catch (JacksonException e) {
			throw new LinkRefusal(LinkRefusal.MALFORMED, "malformed message: " + e.getOriginalMessage());
		}
	}
}
