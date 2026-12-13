package ch.fahsel.bestnode.server.game;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

/**
 * The events of all running games, as a hot stream without replay. F03 builds the spectators' state from
 * it; until then nobody subscribes and the events are dropped by the sink, which is intended.
 */
@Component
public class GameEvents {

	private final Sinks.Many<GameEvent> sink = Sinks.many().multicast().directBestEffort();

	/** The events from now on. */
	public Flux<GameEvent> events() {
		return sink.asFlux();
	}

	/** Publishes an event; serialized, because games run on different threads. */
	/** Tells the spectators of a game how busy its sides' machines are (F20); the tournaments know it, not the game. */
	public void publishLoad(GameEvent.LoadChanged changed) {
		publish(changed);
	}

	synchronized void publish(GameEvent event) {
		sink.tryEmitNext(event);
	}
}
