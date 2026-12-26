package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.i18n.Text;

import ch.fahsel.bestnode.protocol.LimitsChange;
import ch.fahsel.bestnode.protocol.LimitsCheck;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.AccessProperties;
import ch.fahsel.bestnode.server.book.BookUse;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.account.ClientUse;
import ch.fahsel.bestnode.server.account.UserTournaments;
import ch.fahsel.bestnode.server.game.ClientNotices;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Held;
import ch.fahsel.bestnode.server.game.Holding;
import ch.fahsel.bestnode.server.game.LimitsDesk;
import ch.fahsel.bestnode.server.game.Lobby;
import ch.fahsel.bestnode.server.game.Pausing;
import ch.fahsel.bestnode.server.game.PlayerDirectory;
import ch.fahsel.bestnode.server.game.RunningGame;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.concurrent.Queues;

/**
 * Runs the tournaments: loads them, then feeds {@link Tournaments} one input at a time (requests, lobbies,
 * finished games) and carries out its effects: writes, events and games. The
 * one place in {@code tournament} that subscribes. When the server stops, it interrupts the running games and
 * stores them before it reports itself stopped (F06), within {@code bestnode.shutdown.timeout}; it stops before
 * {@code link} closes the clients.
 */
@Component
public class TournamentDirector implements SmartLifecycle, ClientUse, BookUse, UserTournaments, LimitsDesk {

	private static final Logger LOG = LoggerFactory.getLogger(TournamentDirector.class);

	/** How long a request may wait for the tournaments; they answer in milliseconds unless the director died. */
	private static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(30);

	private final Sinks.Many<Input> requests = Sinks.many().unicast().onBackpressureBuffer();

	/** The server's stop report, for the shutdown timeout, which runs beside the inputs so that none can hold it up. */
	private final Sinks.One<Runnable> stops = Sinks.one();

	/**
	 * Queued tournaments to start (F33), kept until {@link TournamentStarts} subscribes; it stays open when that one
	 * stops, so that it can subscribe again.
	 */
	private final Sinks.Many<UUID> queuedStarts = Sinks.many().multicast().onBackpressureBuffer(Queues.SMALL_BUFFER_SIZE, false);

	/**
	 * How long after the server's start the queued tournaments it found wait (F33), so that the clients are back and
	 * auto-join and fillers draw from them.
	 */
	private static final Duration RESTART_GRACE = Duration.ofMinutes(1);

	/**
	 * How long after the server's start replacement games wait for an engine that is away before they start without
	 * it (F12, ADR 0059; Peter, 2026-12-16: 15 minutes).
	 */
	private static final Duration REPLACEMENT_GRACE = Duration.ofMinutes(15);

	private final TournamentRepository repository;

	private final PlayerDirectory directory;

	private final GameRunner runner;

	private final TournamentEvents events;

	private final TournamentProperties properties;

	private final ShutdownProperties shutdown;

	private final AccessProperties access;

	private final GameEvents gameEvents;

	private final ClientNotices notices;

	private final UpdateProperties update;

	private final UpdateInstaller installer;

	private final BlockingEdge edge;

	/** The latest rankings, for a Swiss's seeding (F36). */
	private final RankingsLifecycle rankings;

	private Disposable running;

	TournamentDirector(TournamentRepository repository, PlayerDirectory directory, GameRunner runner,
			TournamentEvents events, TournamentProperties properties, ShutdownProperties shutdown, AccessProperties access,
			GameEvents gameEvents, ClientNotices notices, UpdateProperties update, UpdateInstaller installer,
			BlockingEdge edge, RankingsLifecycle rankings) {
		this.gameEvents = gameEvents;
		this.notices = notices;
		this.update = update;
		this.installer = installer;
		this.edge = edge;
		this.rankings = rankings;
		this.repository = repository;
		this.directory = directory;
		this.runner = runner;
		this.events = events;
		this.properties = properties;
		this.shutdown = shutdown;
		this.access = access;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = run().subscribe(nothing -> {
			}, error -> LOG.error("The tournament director stopped: {}", error.getMessage(), error));
		}
	}

	/** Stops at once: the running games end without being stored, as in a crash. */
	@Override
	public synchronized void stop() {
		if (running != null) {
			running.dispose();
			running = null;
		}
	}

	/**
	 * Stops as the server stops (F06): the running games are interrupted and stored, then {@code callback} runs, at
	 * the latest after {@code bestnode.shutdown.timeout}. Nothing blocks; the running subscription does the work.
	 */
	@Override
	public void stop(Runnable callback) {
		if (!isRunning()) {
			callback.run();
			return;
		}
		var reported = new AtomicBoolean();
		Runnable report = () -> {
			if (reported.compareAndSet(false, true)) {
				stop();
				callback.run();
			}
		};
		submit(new Input.Stop(report));
		stops.tryEmitValue(report);
	}

	@Override
	public synchronized boolean isRunning() {
		return running != null && !running.isDisposed();
	}

	/** The queued tournaments whose owner's running tournament has ended, to start in this order (F33). */
	Flux<UUID> queuedStarts() {
		return queuedStarts.asFlux();
	}

	/** The site's pause as everyone may see it (F24). */
	public Mono<Object> sitePause() {
		return ask(Tournaments::sitePause).map(Effects::reply);
	}

	/** The scheduled update as everyone may see it (F27). */
	public Mono<Object> siteUpdate() {
		return ask(tournaments -> tournaments.siteUpdate(Instant.now())).map(Effects::reply);
	}

	/**
	 * Early access found a new release, downloaded and verified (F28 §7): the server updates to it once every running
	 * game is held (F53).
	 * Emits the update as everyone may see it.
	 */
	public Mono<Object> earlyAccess(String serverVersion, String clientVersion, String minimumProtocol) {
		return ask(tournaments -> tournaments.earlyAccess(serverVersion, clientVersion, minimumProtocol, Instant.now()))
			.map(Effects::reply);
	}

	/** A tournament as it is now, or empty for an unknown one. */
	public Mono<TournamentView> view(UUID id) {
		return ask(tournaments -> tournaments.view(id))
			.flatMap(effects -> Mono.justOrEmpty((TournamentView) effects.reply()));
	}

	/** A tournament as the viewer ({@code null} for a guest) may see it, or empty when unknown or not visible (F05). */
	public Mono<TournamentView> view(UUID id, Account viewer) {
		return ask(tournaments -> tournaments.view(id, viewer, access.guestSpectating()))
			.flatMap(effects -> Mono.justOrEmpty((TournamentView) effects.reply()));
	}

	/** The ids of the tournaments the viewer may see (F05). */
	@SuppressWarnings("unchecked")
	public Mono<Set<UUID>> visible(Account viewer) {
		return ask(tournaments -> tournaments.visible(viewer, access.guestSpectating()))
			.mapNotNull(effects -> (Set<UUID>) effects.reply())
			// no answer in time: nothing private shows rather than ending the viewer's stream
			.defaultIfEmpty(Set.of());
	}

	/** Whether the viewer may see the tournament; a game without one is visible to admins alone. */
	public Mono<Boolean> canSee(UUID tournamentId, Account viewer) {
		if (tournamentId == null) {
			return Mono.just(viewer != null && viewer.admin());
		}
		return view(tournamentId, viewer).hasElement();
	}

	@Override
	public Mono<Boolean> inUse(String client) {
		return ask(tournaments -> tournaments.inUse(client)).map(effects -> Boolean.TRUE.equals(effects.reply()));
	}

	@Override
	@SuppressWarnings("unchecked")
	public Mono<Map<UUID, List<String>>> unstartedUses() {
		return ask(Tournaments::bookUses).map(effects -> effects.reply() instanceof Map<?, ?> uses
				? (Map<UUID, List<String>>) uses : Map.of());
	}

	@Override
	public Mono<UserFootprint> footprint(UUID userId, String username) {
		return ask(tournaments -> tournaments.userFootprint(userId, username)).map(effects -> (UserFootprint) effects.reply());
	}

	@Override
	public Mono<UserFootprint> leave(UUID userId, String username, boolean closing, Instant now) {
		return ask(tournaments -> tournaments.leave(userId, username, closing, now)).flatMap(effects ->
				effects.failure() != null ? Mono.error(new IllegalStateException(effects.failure().reason()))
						: Mono.just((UserFootprint) effects.reply()));
	}

	@Override
	public Mono<Void> unblocked(UUID userId) {
		return ask(tournaments -> tournaments.unblocked(userId)).then();
	}

	@Override
	public Mono<Boolean> involved(String username) {
		return ask(tournaments -> tournaments.involved(username)).map(effects -> Boolean.TRUE.equals(effects.reply()));
	}

	@Override
	public Mono<Void> renamed(UUID userId, String username) {
		return ask(tournaments -> tournaments.userRenamed(userId, username)).then();
	}

	@Override
	@SuppressWarnings("unchecked")
	public Mono<Set<String>> connectedClients() {
		return ask(Tournaments::connectedClients).map(effects -> effects.reply() instanceof Set<?> clients
				? (Set<String>) clients : Set.of());
	}

	@Override
	public Mono<Message> limits(String client, Message request) {
		return ask(tournaments -> tournaments.limits(client, request, Instant.now())).map(effects ->
				effects.reply() instanceof Message answer ? answer
						: Tournaments.refusedImpact(requestId(request), null, effects.failure() == null
								? "the server did not answer" : effects.failure().reason()));
	}

	private static UUID requestId(Message request) {
		return switch (request) {
			case LimitsCheck check -> check.requestId();
			case LimitsChange change -> change.requestId();
			default -> null;
		};
	}

	/** What the tournaments hold of the engines now, for the online overview (F43). */
	public Mono<Presence> presence() {
		return ask(Tournaments::presence)
			.map(effects -> effects.reply() instanceof Presence presence ? presence : Presence.NONE);
	}

	/** Hands a request to the tournaments; the effects come back once they are carried out. */
	Mono<Effects> ask(Function<Tournaments, Effects> request) {
		return Mono.defer(() -> {
			Sinks.One<Effects> reply = Sinks.one();
			submit(new Input.Request(request, reply));
			return reply.asMono();
		}).timeout(ANSWER_TIMEOUT, Mono.fromSupplier(() -> new Effects()
			.fail(new Failure(503, null, Text.of("server.tournaments.tournamentsDidNotAnswer", "seconds", ANSWER_TIMEOUT.toSeconds())))));
	}

	private synchronized void submit(Input input) {
		requests.tryEmitNext(input);
	}

	/** Loads the tournaments and handles every input until cancelled. */
	Flux<Void> run() {
		return Flux.defer(() -> {
			Sinks.Many<Running> launches = Sinks.many().unicast().onBackpressureBuffer();
			Map<UUID, Sinks.One<GameRunner.Abort>> aborts = new HashMap<>();
			Map<UUID, Sinks.Many<Holding>> freezes = new HashMap<>();
			var stopping = new Stopping();
			// T of the scheduled update (F27): the latest one counts, an empty one clears the timer.
			Sinks.Many<Optional<Instant>> updateTimer = Sinks.many().replay().latest();
			// The server stops for its update once the clients were told (F27), installing its version (F28).
			Sinks.One<Optional<String>> updating = Sinks.one();
			Flux<Input> updateInputs = Flux.merge(
					updateTimer.asFlux()
						.switchMap(at -> at.map(time -> Mono.delay(until(time)).<Input>map(tick -> new Input.Tick()))
							.orElse(Mono.empty())),
					Flux.interval(update.tick(), update.tick()).onBackpressureLatest().map(tick -> new Input.Tick()));
			Mono<Void> stopForUpdate = updating.asMono()
				.flatMap(version -> edge.blocking(() -> {
					LOG.info("The server stops for its update{}", version.map(each -> " to " + each).orElse(""));
					installer.stopFor(version.orElse(null));
					return true;
				}))
				.then();
			Flux<Input> ended = launches.asFlux()
				.flatMap(game -> runner
					.play(game.setup(), game.abort().asMono(), game.followWait(),
							new Pausing(game.holding().asFlux(),
									held -> submit(new Input.HeldChanged(game.setup().id(), held)), game.restored()))
					.onErrorResume(error -> {
						LOG.error("Game {} failed: {}", game.setup().id(), error.getMessage(), error);
						return Mono.just(notPlayed(game.setup(), error.getMessage()));
					})
					.map(Input.GameEnded::new), Integer.MAX_VALUE);
			// The timeout starts with the stop request, whatever input is being carried out at that moment.
			Mono<Void> stopTimeout = stops.asMono()
				.flatMap(report -> Mono.delay(shutdown.timeout()).doOnNext(late -> {
					LOG.warn("The running games were not all stored within the shutdown timeout; they continue from"
							+ " their last written move");
					report.run();
				}))
				.then();
			Mono<Optional<SiteUpdate>> latest = repository.latestUpdate()
				.map(Optional::of)
				.defaultIfEmpty(Optional.empty());
			// an update under way: whether the launcher undid its version (F28)
			Mono<Optional<String>> undone = latest.flatMap(stored -> stored
				.filter(found -> found.state() == SiteUpdate.State.UPDATING && found.serverVersion() != null)
				.map(found -> installer.undone(found.serverVersion()).onErrorResume(error -> {
					LOG.warn("Whether the update to {} was undone cannot be read: {}", found.serverVersion(),
							error.getMessage());
					return Mono.just(Optional.empty());
				}))
				.orElse(Mono.just(Optional.empty())));
			return Mono.zip(repository.load(), repository.leftBehind(), repository.pauses(), latest, undone,
					repository.series().zipWith(repository.rotations()), repository.dues(),
					repository.blockedOwners())
				.flatMapMany(loaded -> {
				var restart = new Effects();
				var tournaments = new Tournaments(loaded.getT1(), loaded.getT2(), loaded.getT3(), properties,
						UUID::randomUUID, restart, Instant.now());
				tournaments.updateProperties(update);
				tournaments.ratings(rankings::rating);
				tournaments.restoreSeries(loaded.getT6().getT1(), loaded.getT7());
				tournaments.restoreRotations(loaded.getT6().getT2());
				tournaments.restoreBlocked(loaded.getT8());
				tournaments.restoreUpdate(loaded.getT4().orElse(null), Instant.now(), restart, loaded.getT5().orElse(null),
						installer.version());
				LOG.info("{} tournaments loaded, {} games left behind by the last run", loaded.getT1().size(),
						loaded.getT2().size());
				// the queued tournaments found at the start wait for the clients to come back (F33)
				List<UUID> queued = List.copyOf(restart.queuedStarts);
				restart.queuedStarts.clear();
				Mono<Input> queuedLater = queued.isEmpty() ? Mono.empty()
						: Mono.delay(RESTART_GRACE).map(tick -> new Input.QueuedLater(queued));
				// replacement games whose engine is still away go on without it after the grace (F12)
				Mono<Input> graceOver = Mono.delay(REPLACEMENT_GRACE).map(tick -> new Input.RestartGraceOver());
				// the games held for an update go on once this version has proven that it starts (F53)
				Mono<Input> proven = installer.proven().then(Mono.fromSupplier(Input.Proven::new));
				Flux<Input> inputs = Flux.merge(requests.asFlux(), directory.lobby().map(Input.LobbyChanged::new),
						ended, updateInputs, queuedLater, graceOver, proven);
				// One input at a time, each carried out before the next is handled.
				tournaments.refreshPauses(restart);
				return carryOut(new Handled(restart, null), launches, aborts, freezes, updateTimer, updating)
					.thenMany(inputs.concatMap(input -> Mono
						.defer(() -> carryOut(handle(tournaments, input, aborts, stopping), launches, aborts, freezes,
								updateTimer, updating))
						.then(Mono.fromRunnable(() -> stopping.finishIfDone(aborts)))));
			}).then().mergeWith(stopTimeout).mergeWith(stopForUpdate);
		});
	}

	private static Handled handle(Tournaments tournaments, Input input, Map<UUID, Sinks.One<GameRunner.Abort>> aborts,
			Stopping stopping) {
		Instant now = Instant.now();
		try {
			Handled handled = switch (input) {
				case Input.Stop(Runnable stopped) -> {
					stopping.begin(stopped);
					yield new Handled(tournaments.shutdown(), null);
				}
				case Input.Request(var request, var reply) -> new Handled(request.apply(tournaments), reply);
				case Input.LobbyChanged(Lobby lobby) -> new Handled(tournaments.lobby(lobby, now), null);
				case Input.GameEnded(FinishedGame game) -> {
					aborts.remove(game.setup().id());
					yield new Handled(tournaments.gameEnded(game, now), null);
				}
				case Input.HeldChanged(UUID gameId, Held held) -> new Handled(tournaments.held(gameId, held), null);
				case Input.Tick() -> new Handled(tournaments.tick(now), null);
				case Input.Proven() -> new Handled(tournaments.proven(now), null);
				case Input.RestartGraceOver() -> new Handled(tournaments.restartGraceOver(now), null);
				case Input.QueuedLater(List<UUID> ids) -> {
					var later = new Effects();
					later.queuedStarts.addAll(ids);
					yield new Handled(later, null);
				}
			};
			tournaments.advance(handled.effects(), now);
			tournaments.refreshPauses(handled.effects());
			return handled;
		}
		catch (RuntimeException e) {
			LOG.error("Handling {} failed: {}", input, e.getMessage(), e);
			Sinks.One<Effects> reply = input instanceof Input.Request request ? request.reply() : null;
			return new Handled(new Effects().fail(new Failure(500, null, Text.of("server.tournaments.serverFailed", "problem", e.getMessage()))),
					reply);
		}
	}

	private Mono<Void> carryOut(Handled handled, Sinks.Many<Running> launches,
			Map<UUID, Sinks.One<GameRunner.Abort>> aborts, Map<UUID, Sinks.Many<Holding>> freezes,
			Sinks.Many<Optional<Instant>> updateTimer, Sinks.One<Optional<String>> updating) {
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
			effects.loads.forEach(gameEvents::publishLoad);
			for (Effects.Launch launch : effects.launches) {
				Sinks.One<GameRunner.Abort> abort = Sinks.one();
				aborts.put(launch.setup().id(), abort);
				Sinks.Many<Holding> holding = Sinks.many().replay().latest();
				holding.tryEmitNext(launch.frozen() ? Holding.FROZEN : Holding.FREE);
				freezes.put(launch.setup().id(), holding);
				launches.tryEmitNext(new Running(launch.setup(), abort, launch.followWait(), holding, launch.restored()));
			}
			for (Effects.Freeze freeze : effects.freezes) {
				Optional.ofNullable(freezes.get(freeze.gameId())).ifPresent(holding -> holding.tryEmitNext(freeze.holding()));
			}
			// a game that has ended needs no more
			freezes.keySet().retainAll(aborts.keySet());
			for (Effects.AbortGame stop : effects.aborts) {
				Optional.ofNullable(aborts.get(stop.gameId())).ifPresent(abort -> abort.tryEmitValue(stop.abort()));
			}
			for (Effects.Notice notice : effects.notices) {
				if (notice.client() == null) {
					notices.maintenanceToAll(notice.message());
				}
				else {
					notices.maintenance(notice.client(), notice.message());
				}
			}
			effects.limitsNotices.forEach(notice -> notices.limits(notice.client(), notice.state()));
			effects.queuedStarts.forEach(this::startQueued);
			if (effects.updateTimerChanged) {
				updateTimer.tryEmitNext(Optional.ofNullable(effects.updateAt));
			}
			if (effects.updateNow) {
				notices.goingAway();
				updating.tryEmitValue(Optional.ofNullable(effects.updateVersion));
			}
			if (handled.reply() != null) {
				handled.reply().tryEmitValue(effects);
			}
		})).then();
	}

	private void startQueued(UUID id) {
		Sinks.EmitResult result = queuedStarts.tryEmitNext(id);
		if (result.isFailure()) {
			LOG.warn("The queued tournament {} could not be handed on to start: {}", id, result);
		}
	}

	/** How long until {@code time}; nothing when it has passed. */
	private static Duration until(Instant time) {
		Duration left = Duration.between(Instant.now(), time);
		return left.isNegative() ? Duration.ZERO : left;
	}

	private static FinishedGame notPlayed(GameSetup setup, String reason) {
		Instant now = Instant.now();
		return new FinishedGame(setup, null, Termination.ABANDONED, reason, List.of(), now, now, false);
	}

	/** A game being played and the way to stop it. */
	private record Running(GameSetup setup, Sinks.One<GameRunner.Abort> abort, Duration followWait,
			Sinks.Many<Holding> holding, RunningGame restored) {
	}

	/**
	 * The server's stop, while the running games are interrupted and stored: once none is left the director reports
	 * itself stopped (the shutdown timeout runs beside the inputs, see {@code stops}). Lives in the director's
	 * subscription.
	 */
	private static final class Stopping {

		private Runnable stopped;

		void begin(Runnable whenStopped) {
			if (stopped == null) {
				stopped = whenStopped;
			}
		}

		/** Reports the stop once every interrupted game has been handled. */
		void finishIfDone(Map<UUID, Sinks.One<GameRunner.Abort>> aborts) {
			if (stopped != null && aborts.isEmpty()) {
				finish();
			}
		}

		void finish() {
			Runnable report = stopped;
			stopped = () -> {
			};
			if (report != null) {
				report.run();
			}
		}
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

		/** A pause holds a running game, or it goes on (F24). */
		record HeldChanged(UUID gameId, Held held) implements Input {
		}

		/** Time passes: an update may be due, held or over (F27, F53). */
		record Tick() implements Input {
		}

		/** This version of the server has proven that it starts (F28 §5). */
		record Proven() implements Input {
		}

		/** The queued tournaments the server found at its start, once the clients had time to come back (F33). */
		record QueuedLater(List<UUID> ids) implements Input {
		}

		/** The clients had {@code REPLACEMENT_GRACE} to come back after the start (F12). */
		record RestartGraceOver() implements Input {
		}

		/** The server stops: interrupt and store the running games, then run {@code stopped} (F06). */
		record Stop(Runnable stopped) implements Input {
		}

	}
}
