package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.SeatMessage;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/** A seat whose client is the test. */
final class FakeSeat implements Seat {

	final List<SeatMessage> sent = new CopyOnWriteArrayList<>();

	private final Sinks.Many<SeatMessage> fromClient = Sinks.many().multicast().directBestEffort();

	private final Sinks.Empty<Void> gone = Sinks.empty();

	/** Whether each message was sent from a virtual thread, in the order of {@link #sent}. */
	final List<Boolean> sentFromVirtualThread = new CopyOnWriteArrayList<>();

	volatile long roundTrip;

	/** Completes once the round trip is measured; at once unless a test says otherwise. */
	volatile Mono<Void> measured = Mono.empty();

	@Override
	public Mono<Void> send(SeatMessage message) {
		return Mono.fromRunnable(() -> {
			sentFromVirtualThread.add(Thread.currentThread().isVirtual());
			sent.add(message);
		});
	}

	@Override
	public Flux<SeatMessage> messages() {
		return fromClient.asFlux();
	}

	@Override
	public Mono<Void> gone() {
		return gone.asMono();
	}

	@Override
	public long roundTripMillis() {
		return roundTrip;
	}

	@Override
	public Mono<Void> measured() {
		return measured;
	}

	void client(SeatMessage message) {
		fromClient.tryEmitNext(message);
	}

	void disconnect() {
		gone.tryEmitEmpty();
	}

	SeatMessage last() {
		return sent.getLast();
	}
}
