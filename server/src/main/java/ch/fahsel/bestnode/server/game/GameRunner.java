package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.server.game.Arbiter.Away;
import ch.fahsel.bestnode.server.game.Arbiter.Deadline;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.tablebase.Tablebases;
import ch.fahsel.bestnode.server.tablebase.Wdl;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Plays one game: feeds the {@link Arbiter} the clients' messages, lost connections and timers, each with
 * the time it arrived, and carries out its steps. Times come from Reactor's {@code timestamp} and timers from
 * {@code Mono.delay}, so that tests can run a game in virtual time. A side whose client is away gets its seat back
 * when the client signs in again, for as long as its flag has not fallen (F12); a tournament game is written as it
 * is played ({@link GameJournal}); the first {@code go} waits for the {@link StartGate} as well.
 */
@Component
public class GameRunner {

	/** Why a held game ended that could not go on after an update (F53); the rankings leave these games out. */
	public static final String NOT_CONTINUED = "not continued after an update";

	private final ArbiterProperties properties;

	private final GameEvents events;

	private final PlayerDirectory directory;

	private final GameJournal running;

	private final StartGate gate;

	private final Tablebases tablebases;

	private final BlockingEdge edge;

	public GameRunner(ArbiterProperties properties, GameEvents events, PlayerDirectory directory, GameJournal running,
			StartGate gate, Tablebases tablebases, BlockingEdge edge) {
		this.properties = properties;
		this.events = events;
		this.directory = directory;
		this.running = running;
		this.gate = gate;
		this.tablebases = tablebases;
		this.edge = edge;
	}

	/** Plays the game to its end; cancelling the subscription abandons it without a result. */
	public Mono<FinishedGame> play(GameSetup setup) {
		return play(setup, Mono.never());
	}

	/**
	 * Plays the game to its end, or until {@code abort} emits: then the game ends at once, lost by abandonment
	 * for the abort's loser, without a result when it names none, or interrupted where it is when the abort is an
	 * interruption. Both clients get {@code end} either way.
	 */
	public Mono<FinishedGame> play(GameSetup setup, Mono<Abort> abort) {
		return play(setup, abort, Duration.ZERO);
	}

	/**
	 * Plays the game as {@link #play(GameSetup, Mono)} does; its first {@code go} waits at most {@code followWait} for
	 * the spectators following into it (ADR 0025).
	 */
	public Mono<FinishedGame> play(GameSetup setup, Mono<Abort> abort, Duration followWait) {
		return play(setup, abort, followWait, Pausing.NONE);
	}

	/**
	 * Plays the game as {@link #play(GameSetup, Mono, Duration)} does, held and let go as {@code pausing} says (F24);
	 * a game {@code pausing} restores continues where it was written, as the same game.
	 */
	public Mono<FinishedGame> play(GameSetup setup, Mono<Abort> abort, Duration followWait, Pausing pausing) {
		TablebaseProbe tablebase = setup.adjudication().tablebase() == null ? TablebaseProbe.NONE
				: new TablesProbe(tablebases);
		return Flux.defer(() -> {
			Map<Color, Player> players = new ConcurrentHashMap<>(
					Map.of(Color.WHITE, setup.white(), Color.BLACK, setup.black()));
			Map<Color, Seat> seats = new ConcurrentHashMap<>(Map.of(Color.WHITE, setup.white().seat(setup.id(), Color.WHITE),
					Color.BLACK, setup.black().seat(setup.id(), Color.BLACK)));
			Instant startedAt = pausing.restored() == null ? Instant.now() : pausing.restored().startedAt();
			// The first go waits for the spectators following into the game as well (ADR 0025).
			var arbiter = new Arbiter(setup, properties, color -> seats.get(color).roundTripMillis(), startedAt,
					pausing.restored() == null, tablebase, pausing.restored());
			Sinks.Many<Deadline> deadlines = Sinks.many().unicast().onBackpressureBuffer();
			Sinks.Many<Away> aways = Sinks.many().unicast().onBackpressureBuffer();
			Flux<Input> inputs = Flux.merge(seatInputs(seats.get(Color.WHITE), Color.WHITE),
					seatInputs(seats.get(Color.BLACK), Color.BLACK),
					deadlines.asFlux()
						.switchMap(deadline -> Mono.delay(Duration.ofMillis(deadline.afterMs()))
							.map(tick -> new Input.DeadlineReached(deadline.ply()))),
					aways.asFlux().flatMap(away -> comeBack(setup, away.color(), players, seats)),
					Mono.delay(properties.readyTimeout()).map(tick -> new Input.ReadyTimedOut()),
					gate.open(setup, followWait).onErrorComplete().then(Mono.fromSupplier(Input.Released::new)),
					abort.map(stop -> stop.interrupt() ? new Input.Interrupted(stop.reason())
							: new Input.Aborted(stop.loser(), stop.reason())),
					pausing.holding().distinctUntilChanged().map(Input.Freeze::new),
					// Last, so that the seats are listened to before anything is assigned.
					Mono.just(new Input.Start()));
			return inputs.timestamp()
				.concatMap(input -> step(arbiter, input.getT2(), input.getT1(), tablebase)
					.flatMap(step -> carryOut(setup, startedAt, step, arbiter, seats, deadlines, aways, pausing)))
				.takeUntil(step -> step.finished() != null)
				.mapNotNull(Step::finished);
		}).next();
	}

	/**
	 * Feeds the arbiter one input. A move of a game with tablebases may make the arbiter read the tables, which can
	 * wait for the disk: it goes to the arbiter on a virtual thread (F16).
	 */
	private Mono<Step> step(Arbiter arbiter, Input input, long now, TablebaseProbe tablebase) {
		if (tablebase != TablebaseProbe.NONE && input instanceof Input.FromSeat(Color color, BestMove move)) {
			return edge.blocking(() -> arbiter.on(input, now));
		}
		return Mono.just(arbiter.on(input, now));
	}

	/** The server's tables as an arbiter asks them: none until they have been listed at the start. */
	private record TablesProbe(Tablebases tablebases) implements TablebaseProbe {

		@Override
		public int pieces() {
			return tablebases.current().pieces();
		}

		@Override
		public Optional<Wdl> probe(String fen) {
			return tablebases.current().probe(fen);
		}
	}

	/**
	 * Why the server stops a game.
	 *
	 * @param loser the side that loses by abandonment, or {@code null} when the game does not count
	 * @param reason why, in words
	 * @param interrupt whether the game is interrupted where it is, to be continued by a replacement game (F06)
	 */
	public record Abort(Color loser, String reason, boolean interrupt) {

		/** An abort that is not an interruption. */
		public Abort(Color loser, String reason) {
			this(loser, reason, false);
		}

		/** The server stops: the game is interrupted where it is. */
		public static Abort interruption(String reason) {
			return new Abort(null, reason, true);
		}
	}

	private static Flux<Input> seatInputs(Seat seat, Color color) {
		// ready counts once the round trip is measured, so that the first go has its lag credit (F53)
		return Flux.merge(seat.messages()
			.concatMap(message -> message instanceof Ready ? seat.measured().thenReturn(message) : Mono.just(message))
			.map(message -> new Input.FromSeat(color, message)),
				seat.gone().then(Mono.just(new Input.Disconnected(color))));
	}

	/**
	 * Waits for the client of an absent side to be connected again with the same engine, then gives the side's
	 * seat to the new connection and listens to it. The end of the game ends the wait.
	 */
	private Flux<Input> comeBack(GameSetup setup, Color color, Map<Color, Player> players, Map<Color, Seat> seats) {
		Player gone = players.get(color);
		return directory.lobby()
			.mapNotNull(lobby -> lobby.player(gone.client(), gone.engine().name())
				.filter(player -> !player.equals(gone))
				.orElse(null))
			.next()
			.flatMapMany(player -> Flux.defer(() -> {
				Seat seat = player.seat(setup.id(), color);
				players.put(color, player);
				seats.put(color, seat);
				// Listen to the new seat before the assign of Returned goes out, as for the start.
				return Flux.merge(seatInputs(seat, color), Mono.just(new Input.Returned(color)));
			}));
	}

	private Mono<Step> carryOut(GameSetup setup, Instant startedAt, Step step, Arbiter arbiter, Map<Color, Seat> seats,
			Sinks.Many<Deadline> deadlines, Sinks.Many<Away> aways, Pausing pausing) {
		step.events().forEach(events::publish);
		if (step.events().stream().anyMatch(GameEvent.GameResumed.class::isInstance)) {
			pausing.heldChanged().accept(Held.NO);
		}
		if (step.deadline() != null) {
			deadlines.tryEmitNext(step.deadline());
		}
		if (step.away() != null) {
			aways.tryEmitNext(step.away());
		}
		Mono<Void> sent = Flux.fromIterable(step.messages())
			.concatMap(outgoing -> seats.get(outgoing.to()).send(outgoing.message()))
			.then();
		Mono<Void> written = Flux.fromIterable(step.events())
			.concatMap(event -> switch (event) {
				case GameEvent.GameStarted started -> running.started(setup, startedAt);
				case GameEvent.PlayStarted playStarted -> running.playStarted(setup, playStarted.at());
				case GameEvent.MoveMade made -> running.moved(setup, made);
				case GameEvent.GameHeld held -> running.held(setup, held.since(), arbiter.movesPlayed())
					// an update waits until every game is held and written (F53)
					.doOnNext(whole -> pausing.heldChanged().accept(whole ? Held.WRITTEN : Held.UNWRITTEN))
					.then();
				case GameEvent.GameResumed resumed -> running.resumed(setup, resumed.pause());
				default -> Mono.<Void>empty();
			})
			.then();
		if (!step.goSent()) {
			return sent.then(written).thenReturn(step);
		}
		return sent.then(Mono.just(new Input.GoSent()).timestamp()).map(goSent -> {
			Step timed = arbiter.on(goSent.getT2(), goSent.getT1());
			if (timed.deadline() != null) {
				deadlines.tryEmitNext(timed.deadline());
			}
			return step;
		}).flatMap(done -> written.thenReturn(done));
	}
}
