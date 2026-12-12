package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.MatchProperties.Entrant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;
import reactor.util.function.Tuples;

/**
 * The match of the configuration: before each game it waits until both engines are connected, plays the
 * game, stores it and swaps colours. The one place in {@code game} that subscribes; stopping the server
 * cancels the running game.
 */
@Component
public class Match implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(Match.class);

	private final MatchProperties properties;

	private final PlayerDirectory directory;

	private final GameRunner runner;

	private final GameStore store;

	private Disposable running;

	public Match(MatchProperties properties, PlayerDirectory directory, GameRunner runner, GameStore store) {
		this.properties = properties;
		this.directory = directory;
		this.runner = runner;
		this.store = store;
	}

	@Override
	public synchronized void start() {
		if (properties.enabled() && running == null) {
			running = play().subscribe(score -> LOG.info("Match over: {} ({}) {} {} ({})", properties.white().engine(),
					properties.white().client(), score, properties.black().engine(), properties.black().client()),
					error -> LOG.error("Match stopped: {}", error.getMessage(), error));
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

	/** Plays every game in turn; emits the score from the view of the configured white engine. */
	Mono<Score> play() {
		var control = new TimeControl(properties.time().toMillis(), properties.increment().toMillis());
		return Flux.range(1, properties.games())
			.concatMap(round -> {
				boolean swapped = round % 2 == 0;
				Entrant white = swapped ? properties.black() : properties.white();
				Entrant black = swapped ? properties.white() : properties.black();
				return Mono.defer(() -> players(white, black))
					.map(players -> new GameSetup(UUID.randomUUID(), round, players.getT1(), players.getT2(),
							properties.startPosition(), control))
					.doOnNext(setup -> LOG.info("Game {} of {} starts: {} - {} ({})", round, properties.games(),
							setup.white().displayName(), setup.black().displayName(), setup.id()))
					.flatMap(runner::play)
					// A client that left before the assignment: wait for both again.
					.filter(FinishedGame::assigned)
					.repeatWhenEmpty(Integer.MAX_VALUE, attempts -> attempts)
					.flatMap(game -> game.counted() ? store.save(game).thenReturn(game)
							: Mono.error(new MatchAbortedException("game " + round + " did not count: " + game.reason())))
					.map(game -> Score.of(game.result(), swapped));
			})
			.reduce(new Score(0, 0), Score::plus);
	}

	/** Waits until both engines are connected at the same time. */
	private Mono<Tuple2<Player, Player>> players(Entrant white, Entrant black) {
		LOG.info("Waiting for {} of {} and {} of {}", white.engine(), white.client(), black.engine(), black.client());
		return directory.lobby()
			.doOnNext(lobby -> {
				warnIfEngineMissing(lobby, white);
				warnIfEngineMissing(lobby, black);
			})
			.mapNotNull(lobby -> both(lobby.player(white.client(), white.engine()),
					lobby.player(black.client(), black.engine())))
			.next();
	}

	private static Tuple2<Player, Player> both(Optional<Player> white, Optional<Player> black) {
		return white.isPresent() && black.isPresent() ? Tuples.of(white.get(), black.get()) : null;
	}

	private static void warnIfEngineMissing(Lobby lobby, Entrant entrant) {
		if (lobby.connected(entrant.client()) && lobby.player(entrant.client(), entrant.engine()).isEmpty()) {
			LOG.warn("Client {} is connected but has not reported the engine {}", entrant.client(), entrant.engine());
		}
	}

	/**
	 * Points, from the view of the configured white engine; a draw counts half for each.
	 *
	 * @param white half points of the configured white engine
	 * @param black half points of the configured black engine
	 */
	record Score(int white, int black) {

		static Score of(Result result, boolean swapped) {
			Score score = switch (result) {
				case WHITE_WINS -> new Score(2, 0);
				case BLACK_WINS -> new Score(0, 2);
				case DRAW -> new Score(1, 1);
			};
			return swapped ? new Score(score.black, score.white) : score;
		}

		Score plus(Score other) {
			return new Score(white + other.white, black + other.black);
		}

		@Override
		public String toString() {
			return white / 2.0 + " - " + black / 2.0;
		}
	}

	/** A game of the match did not count, so the match cannot go on. */
	static final class MatchAbortedException extends IllegalStateException {

		MatchAbortedException(String message) {
			super(message);
		}
	}
}
