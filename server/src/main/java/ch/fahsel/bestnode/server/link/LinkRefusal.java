package ch.fahsel.bestnode.server.link;

import java.nio.charset.StandardCharsets;
import org.springframework.web.reactive.socket.CloseStatus;

/** Ends a client's connection with a close code and a reason. */
final class LinkRefusal extends IllegalStateException {

	static final int MALFORMED = 4000;

	static final int UNKNOWN_TOKEN = 4001;

	static final int INCOMPATIBLE_VERSION = 4002;

	/**
	 * A new connection of the same client replaced this one (F06): the server may notice a lost connection only
	 * after the client is back. 4003, "already connected", is no longer sent.
	 */
	static final int REPLACED = 4005;

	/** The server stops for a scheduled update (F27, RFC 6455 "going away"): the client reconnects from T + 2 min. */
	static final int GOING_AWAY = 1001;

	/** The server restarts and will be back: the client reconnects (RFC 6455 "service restart", F06). */
	static final int SERVICE_RESTART = 1012;

	/** No engine, duplicate names, too many engines or limits out of range (ADR 0019). */
	static final int INVALID_ENGINES = 4004;

	private static final int MAX_REASON_BYTES = 123;

	private final int code;

	LinkRefusal(int code, String reason) {
		super(reason);
		this.code = code;
	}

	/** The close status; WebSocket allows at most 123 bytes of reason, so a longer one is cut. */
	CloseStatus status() {
		String reason = getMessage();
		while (reason.getBytes(StandardCharsets.UTF_8).length > MAX_REASON_BYTES) {
			reason = reason.substring(0, reason.length() - 1);
		}
		return new CloseStatus(code, reason);
	}
}
