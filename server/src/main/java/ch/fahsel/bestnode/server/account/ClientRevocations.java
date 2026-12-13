package ch.fahsel.bestnode.server.account;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Clients whose token stopped working, by their name {@code username/client}: a new token, a rename or a deletion.
 * {@code link} closes their connections with 4001.
 */
@Component
public class ClientRevocations {

	private final Sinks.Many<String> revoked = Sinks.many().multicast().directBestEffort();

	/** The names of revoked clients, from now on. */
	public Flux<String> revoked() {
		return revoked.asFlux();
	}

	synchronized void revoke(String client) {
		revoked.tryEmitNext(client);
	}
}
