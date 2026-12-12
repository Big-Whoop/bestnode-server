package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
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
			games.put(started.gameId(), new LiveGame(started.header(), properties.subscriberBuffer()));
		}
		LiveGame game = games.get(event.gameId());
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

	/** The games that run, newest first. */
	List<LiveGame> running() {
		return games.values()
			.stream()
			.filter(game -> game.entry().status() == GameStatus.RUNNING)
			.sorted(Comparator.comparing((LiveGame game) -> game.header().startedAt()).reversed())
			.toList();
	}
}
