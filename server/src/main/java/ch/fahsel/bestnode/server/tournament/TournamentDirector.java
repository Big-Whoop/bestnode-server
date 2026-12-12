package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Runs the tournaments: loads them, then feeds {@link Tournaments} one input at a time (requests, lobbies,
 * finished games, absence timers) and carries out its effects: writes, events, games and timers. The one place
 * in {@code tournament} that subscribes; stopping the server cancels the running games.
 */
@Component
public class TournamentDirector implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(TournamentDirector.class);

	/** How long a request may wait for the tournaments; they answer in milliseconds unless the director died. */
	private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(30);

	private final Sinks.Many<Input> requests = Sinks.many().unicast().onBackpressureBuffer();

	private final TournamentRepository repository;

	private final PlayerDirectory directory;

	private final GameRunner runner;

	private final TournamentEvents events;

	private final TournamentProperties properties;

	private Disposable running;

	TournamentDirector(TournamentRepository repository, PlayerDirectory directory, GameRunner runner,
			TournamentEvents events, TournamentProperties properties) {
		this.repository = repository;
		this.directory = directory;
		this.runner = runner;
		this.events = events;
		this.properties = properties;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = run().subscribe(nothing -> {
			}, error -> LOG.error("The tournament director stopped: {}", error.getMessage(), error));
		}
	}

	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	/** A tournament as it is now, or empty for an unknown one. */
	public Mono<TournamentView> view(UUID id) {
		return ask(tournaments -> tournaments.view(id))
			.flatMap(effects -> Mono.justOrEmpty((TournamentView) effects.reply()));
	}

	/** Hands a request to the tournaments; the effects come back once they are carried out. */
	Mono<Effects> ask(Function<Tournaments, Effects> request) {
		return Mono.defer(() -> {
			Sinks.One<Effects> reply = Sinks.one();
			submit(new Input.Request(request, reply));
			return reply.asMono();
		}).timeout(ANSWER_TIMEOUT, Mono.fromSupplier(() -> new Effects()
			.fail(new Failure(503, null, "the tournaments did not answer within " + ANSWER_TIMEOUT
					+ "; the request may still take effect"))));
	}

	private synchronized void submit(Input input) {
		requests.tryEmitNext(input);
	}

	/** Loads the tournaments and handles every input until cancelled. */
	Flux<Void> run() {
		return Flux.defer(() -> {
			Sinks.Many<Running> launches = Sinks.many().unicast().onBackpressureBuffer();
			Sinks.Many<Effects.Timer> timers = Sinks.many().unicast().onBackpressureBuffer();
			Map<UUID, Sinks.One<GameRunner.Abort>> aborts = new HashMap<>();
			Flux<Input> ended = launches.asFlux()
				.flatMap(game -> runner.play(game.setup(), game.abort().asMono())
					.onErrorResume(error -> {
						LOG.error("Game {} failed: {}", game.setup().id(), error.getMessage(), error);
						return Mono.just(notPlayed(game.setup(), error.getMessage()));
					})
					.map(Input.GameEnded::new), Integer.MAX_VALUE);
			Flux<Input> due = timers.asFlux()
				.flatMap(timer -> Mono.delay(timer.delay()).thenReturn(new Input.AbsenceDue(timer)), Integer.MAX_VALUE);
			return repository.load().flatMapMany(loaded -> {
				var restart = new Effects();
				var tournaments = new Tournaments(loaded, properties, directory.configuredClients(), UUID::randomUUID,
						restart);
				LOG.info("{} tournaments loaded", loaded.size());
				Flux<Input> inputs = Flux.merge(requests.asFlux(), directory.lobby().map(Input.LobbyChanged::new),
						ended, due);
				// One input at a time, each carried out before the next is handled.
				return carryOut(new Handled(restart, null), launches, timers, aborts).thenMany(inputs
					.concatMap(input -> Mono.defer(() -> carryOut(handle(tournaments, input, aborts), launches, timers,
							aborts))));
			});
		});
	}

	private static Handled handle(Tournaments tournaments, Input input, Map<UUID, Sinks.One<GameRunner.Abort>> aborts) {
		Instant now = Instant.now();
		try {
			return switch (input) {
				case Input.Request(var request, var reply) -> new Handled(request.apply(tournaments), reply);
				case Input.LobbyChanged(Lobby lobby) -> new Handled(tournaments.lobby(lobby, now), null);
				case Input.GameEnded(FinishedGame game) -> {
					aborts.remove(game.setup().id());
					yield new Handled(tournaments.gameEnded(game, now), null);
				}
				case Input.AbsenceDue(Effects.Timer timer) -> new Handled(
						tournaments.absenceDue(timer.tournamentId(), timer.entrant(), timer.since(), now), null);
			};
		}
		catch (RuntimeException e) {
			LOG.error("Handling {} failed: {}", input, e.getMessage(), e);
			Sinks.One<Effects> reply = input instanceof Input.Request request ? request.reply() : null;
			return new Handled(new Effects().fail(new Failure(500, null, "the server failed: " + e.getMessage())),
					reply);
		}
	}

	private Mono<Void> carryOut(Handled handled, Sinks.Many<Running> launches, Sinks.Many<Effects.Timer> timers,
			Map<UUID, Sinks.One<GameRunner.Abort>> aborts) {
		Effects effects = handled.effects();
		// The state in memory has changed already and is what the games follow, so a failed write must not stop
		// the launches, aborts and events: the tournament goes on, and the next write of the same rows repairs it.
		Mono<Void> written = repository.write(effects.writes).onErrorResume(error -> {
			LOG.error("Storing tournament changes failed, going on with the state in memory: {}", error.getMessage(),
					error);
			return Mono.empty();
		});
		return written.then(Mono.fromRunnable(() -> {
			effects.events.forEach(events::publish);
			for (Effects.Launch launch : effects.launches) {
				Sinks.One<GameRunner.Abort> abort = Sinks.one();
				aborts.put(launch.setup().id(), abort);
				launches.tryEmitNext(new Running(launch.setup(), abort));
			}
			for (Effects.AbortGame stop : effects.aborts) {
				Optional.ofNullable(aborts.get(stop.gameId())).ifPresent(abort -> abort.tryEmitValue(stop.abort()));
			}
			effects.timers.forEach(timers::tryEmitNext);
			if (handled.reply() != null) {
				handled.reply().tryEmitValue(effects);
			}
		})).then();
	}

	private static FinishedGame notPlayed(GameSetup setup, String reason) {
		Instant now = Instant.now();
		return new FinishedGame(setup, null, Termination.ABANDONED, reason, List.of(), now, now, false);
	}

	/** A game being played and the way to stop it. */
	private record Running(GameSetup setup, Sinks.One<GameRunner.Abort> abort) {
	}

	/** Effects to carry out, and where the reply goes, if anyone waits for one. */
	private record Handled(Effects effects, Sinks.One<Effects> reply) {
	}

	/** What the director handles, one at a time. */
	sealed interface Input {

		/** A request from the API. */
		record Request(Function<Tournaments, Effects> request, Sinks.One<Effects> reply) implements Input {
		}

		/** The connected clients changed. */
		record LobbyChanged(Lobby lobby) implements Input {
		}

		/** A game ended or could not be played. */
		record GameEnded(FinishedGame game) implements Input {
		}

		/** An absence timer ran out. */
		record AbsenceDue(Effects.Timer timer) implements Input {
		}
	}
}
