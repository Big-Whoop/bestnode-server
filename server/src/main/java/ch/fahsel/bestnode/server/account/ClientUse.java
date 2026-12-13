package ch.fahsel.bestnode.server.account;

import reactor.core.publisher.Mono;

/**
 * Whether a client plays or has an entry in a tournament that is not finished; such a client cannot be renamed or
 * deleted. Implemented by {@code tournament}, so that {@code account} does not depend on it.
 */
public interface ClientUse {

	/** Whether the client, named {@code username/client}, is in use. */
	Mono<Boolean> inUse(String client);
}
