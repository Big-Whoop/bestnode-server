package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.SeatMessage;
import java.util.UUID;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * An entrant whose client is away when its game is due (F12): the game starts without it, its seat is away from the
 * start, and the side gets its seat when the client signs in again with the engine, or loses on time.
 *
 * @param client the client's name
 * @param engine the engine as it was last reported
 */
public record AwayPlayer(String client, EngineDescription engine) implements Player {

	@Override
	public Seat seat(UUID gameId, Color color) {
		return AwaySeat.INSTANCE;
	}

	/** A seat nobody holds: its connection is gone from the start, and what it is sent goes nowhere. */
	private enum AwaySeat implements Seat {

		INSTANCE;

		@Override
		public Mono<Void> send(SeatMessage message) {
			return Mono.empty();
		}

		@Override
		public Flux<SeatMessage> messages() {
			return Flux.empty();
		}

		@Override
		public Mono<Void> gone() {
			return Mono.empty();
		}

		@Override
		public long roundTripMillis() {
			return 0;
		}
	}
}
