package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Message;
import reactor.core.publisher.Mono;

/**
 * Where a connected client asks what changing its limits would cost and changes them (F44, ADR 0060). Implemented by
 * the tournaments, which know what each client is committed to, so that {@code link} does not depend on them.
 */
public interface LimitsDesk {

	/**
	 * Answers a {@code limitsCheck} with a {@code limitsImpact}, or a {@code limitsChange} with a {@code limitsState}
	 * or, when refused, a fresh {@code limitsImpact}.
	 *
	 * @param client the client, {@code username/client}
	 * @param request its {@code limitsCheck} or {@code limitsChange}
	 * @return the answer to send it
	 */
	Mono<Message> limits(String client, Message request);
}
