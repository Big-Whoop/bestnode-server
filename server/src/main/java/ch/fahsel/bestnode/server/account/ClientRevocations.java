package ch.fahsel.bestnode.server.account;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * Clients whose connection must end, by their name {@code username/client}: their token stopped working (a new token,
 * a deletion), which {@code link} closes with 4001, or they were renamed, which it closes so that they come back
 * under the new name with the same token.
 */
@Component
public class ClientRevocations {

	private final Sinks.Many<Revocation> revoked = Sinks.many().multicast().directBestEffort();

	/** The revoked clients, from now on. */
	public Flux<Revocation> revoked() {
		return revoked.asFlux();
	}

	synchronized void revoke(String client) {
		revoked.tryEmitNext(new Revocation(client, false));
	}

	synchronized void renamed(String client) {
		revoked.tryEmitNext(new Revocation(client, true));
	}

	/**
	 * A client to close.
	 *
	 * @param client its former name, {@code username/client}
	 * @param renamed whether its token still works under a new name
	 */
	public record Revocation(String client, boolean renamed) {
	}
}
