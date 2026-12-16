package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * The running games for their spectators, built from {@link GameEvents}. A finished game stays for
 * {@code finished-retention}, until its store has saved it. Starts before the games do, so that it sees every
 * game from its start.
 */
@Component
public class LiveGames implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(LiveGames.class);

	private final GameEvents events;

	private final LiveProperties properties;

	private final Map<UUID, LiveGame> games = new ConcurrentHashMap<>();

	/** The machine load of games told before they started (F20), at most {@link #EARLY_LOADS}. */
	private final Map<UUID, GameEvent.LoadChanged> earlyLoads = new ConcurrentHashMap<>();

	private static final int EARLY_LOADS = 1_000;

	/** How often {@link #started} looks for a game that has not started yet. */
	static final Duration START_POLL = Duration.ofMillis(100);

	private Disposable running;

	public LiveGames(GameEvents events, LiveProperties properties) {
		this.events = events;
		this.properties = properties;
	}

	@Override
	public synchronized void start() {
		if (running == null) {
			running = follow().subscribe(id -> LOG.debug("Game {} left the live games", id),
					error -> LOG.error("Live games stopped: {}", error.getMessage(), error));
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

	@Override
	public int getPhase() {
		return DEFAULT_PHASE - 1;
	}

	/** Applies every event; emits the id of each finished game when it leaves, after the retention. */
	Flux<UUID> follow() {
		return events.events()
			.doOnNext(this::apply)
			.ofType(GameEvent.GameEnded.class)
			.flatMap(ended -> Mono.delay(properties.finishedRetention())
				.doOnNext(tick -> games.remove(ended.gameId()))
				.thenReturn(ended.gameId()), Integer.MAX_VALUE);
	}

	private void apply(GameEvent event) {
		if (event instanceof GameEvent.GameStarted started) {
			var game = new LiveGame(started.header(), properties.subscriberBuffer());
			games.put(started.gameId(), game);
			game.apply(event);
			// The tournaments may tell the load before the game itself has started (F20).
			Optional.ofNullable(earlyLoads.remove(started.gameId())).ifPresent(game::apply);
			return;
		}
		LiveGame game = games.get(event.gameId());
		if (game == null && event instanceof GameEvent.LoadChanged changed) {
			if (earlyLoads.size() >= EARLY_LOADS && !earlyLoads.containsKey(changed.gameId())) {
				// loads of launches that never started pile up only here: drop them, a later change tells them again
				earlyLoads.clear();
			}
			earlyLoads.put(changed.gameId(), changed);
			return;
		}
		if (event instanceof GameEvent.GameEnded) {
			earlyLoads.remove(event.gameId());
		}
		if (game == null) {
			LOG.debug("Event of a game that is not followed: {}", event);
			return;
		}
		game.apply(event);
	}

	/** A game that runs or has just ended. */
	Optional<LiveGame> game(UUID id) {
		return Optional.ofNullable(games.get(id));
	}

	/**
	 * The game once it runs, looked for every {@link #START_POLL} for at most {@code within}; empty when it has not
	 * started by then. A page that follows into a game may ask for it a moment before the game has started. It looks
	 * instead of listening to the events, so that nothing of the request runs while a game's event is published.
	 */
	Mono<LiveGame> started(UUID id, Duration within) {
		return Flux.interval(Duration.ZERO, START_POLL)
			.onBackpressureDrop()
			.mapNotNull(tick -> games.get(id))
			.next()
			.timeout(within, Mono.fromSupplier(() -> games.get(id)));
	}

	/** The games that run, newest first. */
	List<LiveGame> running() {
		return games.values()
			.stream()
			.filter(game -> game.entry().status() == GameStatus.RUNNING)
			.sorted(Comparator.comparing((LiveGame game) -> game.header().startedAt()).reversed())
			.toList();
	}
}
