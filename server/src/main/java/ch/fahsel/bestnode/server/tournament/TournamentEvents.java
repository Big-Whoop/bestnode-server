package ch.fahsel.bestnode.server.tournament;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/** The changes of all tournaments, as a hot stream without replay; a spectator starts from a snapshot. */
@Component
public class TournamentEvents {

	private final Sinks.Many<TournamentEvent> sink = Sinks.many().multicast().directBestEffort();

	/** The events from now on. */
	public Flux<TournamentEvent> events() {
		return sink.asFlux();
	}

	/** Publishes an event; serialized, although only the director publishes. */
	synchronized void publish(TournamentEvent event) {
		sink.tryEmitNext(event);
	}
}
