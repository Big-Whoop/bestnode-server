package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.server.game.Arbiter.Deadline;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Plays one game: feeds the {@link Arbiter} the clients' messages, lost connections and timers, each with
 * the time it arrived, and carries out its steps. Times come from Reactor's {@code timestamp} and timers from
 * {@code Mono.delay}, so that tests can run a game in virtual time.
 */
@Component
public class GameRunner {

	private final ArbiterProperties properties;

	private final GameEvents events;

	public GameRunner(ArbiterProperties properties, GameEvents events) {
		this.properties = properties;
		this.events = events;
	}

	/** Plays the game to its end; cancelling the subscription abandons it without a result. */
	public Mono<FinishedGame> play(GameSetup setup) {
		return play(setup, Mono.never());
	}

	/**
	 * Plays the game to its end, or until {@code abort} emits: then the game ends at once, lost by abandonment
	 * for the abort's loser, or without a result when it names none. Both clients get {@code end} either way.
	 */
	public Mono<FinishedGame> play(GameSetup setup, Mono<Abort> abort) {
		return Flux.defer(() -> {
			Map<Color, Seat> seats = Map.of(Color.WHITE, setup.white().seat(setup.id(), Color.WHITE), Color.BLACK,
					setup.black().seat(setup.id(), Color.BLACK));
			var arbiter = new Arbiter(setup, properties, color -> seats.get(color).roundTripMillis(), Instant.now());
			Sinks.Many<Deadline> deadlines = Sinks.many().unicast().onBackpressureBuffer();
			Flux<Input> inputs = Flux.merge(seatInputs(seats, Color.WHITE), seatInputs(seats, Color.BLACK),
					deadlines.asFlux()
						.switchMap(deadline -> Mono.delay(Duration.ofMillis(deadline.afterMs()))
							.map(tick -> new Input.DeadlineReached(deadline.ply()))),
					Mono.delay(properties.readyTimeout()).map(tick -> new Input.ReadyTimedOut()),
					abort.map(stop -> new Input.Aborted(stop.loser(), stop.reason())),
					// Last, so that the seats are listened to before anything is assigned.
					Mono.just(new Input.Start()));
			return inputs.timestamp()
				.concatMap(input -> carryOut(arbiter.on(input.getT2(), input.getT1()), arbiter, seats, deadlines))
				.takeUntil(step -> step.finished() != null)
				.mapNotNull(Step::finished);
		}).next();
	}

	/**
	 * Why the server stops a game.
	 *
	 * @param loser the side that loses by abandonment, or {@code null} when the game does not count
	 * @param reason why, in words
	 */
	public record Abort(Color loser, String reason) {
	}

	private static Flux<Input> seatInputs(Map<Color, Seat> seats, Color color) {
		Seat seat = seats.get(color);
		return Flux.merge(seat.messages().map(message -> new Input.FromSeat(color, message)),
				seat.gone().then(Mono.just(new Input.Disconnected(color))));
	}

	private Mono<Step> carryOut(Step step, Arbiter arbiter, Map<Color, Seat> seats, Sinks.Many<Deadline> deadlines) {
		step.events().forEach(events::publish);
		Mono<Void> sent = Flux.fromIterable(step.messages())
			.concatMap(outgoing -> seats.get(outgoing.to()).send(outgoing.message()))
			.then();
		if (!step.goSent()) {
			return sent.thenReturn(step);
		}
		return sent.then(Mono.just(new Input.GoSent()).timestamp()).map(goSent -> {
			Step timed = arbiter.on(goSent.getT2(), goSent.getT1());
			if (timed.deadline() != null) {
				deadlines.tryEmitNext(timed.deadline());
			}
			return step;
		});
	}
}
