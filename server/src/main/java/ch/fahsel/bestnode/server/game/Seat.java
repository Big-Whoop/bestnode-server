package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.SeatMessage;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** One side of one game, held by an engine of a connected client. Implemented by {@code link}. */
public interface Seat {

	/** Sends a message about this seat to its client. A server {@code end} releases the seat. */
	Mono<Void> send(SeatMessage message);

	/** The client's messages about this seat ({@code ready}, {@code info}, {@code bestmove}, {@code end}); hot. */
	Flux<SeatMessage> messages();

	/** Completes when the client's connection has ended. */
	Mono<Void> gone();

	/** The median round trip of the client's connection in milliseconds; 0 before the first one. */
	long roundTripMillis();

	/**
	 * Completes once the connection's round trip is measured (F53), so that no clock starts without its lag credit;
	 * at once where nothing is measured.
	 */
	default Mono<Void> measured() {
		return Mono.empty();
	}
}
