package ch.fahsel.bestnode.server.support;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.protocol.Version;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * The answers of a well-behaved client whose engines play random legal moves: engines after the server's hello,
 * pong, ready, bestmove. It counts the games it plays at the same time.
 */
public final class PlayingClient implements Function<Message, Flux<Message>> {

	private final List<String> engines;

	private final Limits limits;

	private final Random random;

	private final AutoJoin autoJoin;

	private final Map<UUID, String> startFens = new ConcurrentHashMap<>();

	private final Set<UUID> games = new HashSet<>();

	private int mostGames;

	/** What each engine of a playing client uses per game (F22): one thread and 100 MB. */
	public static final Footprint FOOTPRINT = new Footprint(1, 100);

	/** Limits for one game at a time, as before F09. */
	public static final Limits ONE_GAME = limits(1, 1);

	/**
	 * Hard limits that carry what loaded and busy engines carried before F22: {@code busy} threads and
	 * {@code loaded} × 100 MB, all of it for auto-join.
	 */
	public static Limits limits(int loaded, int busy) {
		return new Limits(busy, loaded * FOOTPRINT.memoryMb(), 100);
	}

	/** A client with one engine that plays one game at a time, as before F09. */
	public PlayingClient(String engine, long seed) {
		this(List.of(engine), ONE_GAME, seed);
	}

	/** A client with several engines and its limits. */
	public PlayingClient(List<String> engines, Limits limits, long seed) {
		this(engines, limits, seed, null);
	}

	/** A client whose engines join tournaments by themselves with these criteria (F21). */
	public PlayingClient(List<String> engines, Limits limits, long seed, AutoJoin autoJoin) {
		this.engines = List.copyOf(engines);
		this.limits = limits;
		this.random = new Random(seed);
		this.autoJoin = autoJoin;
	}

	/** The most games this client held at the same time. */
	public synchronized int mostGamesAtOnce() {
		return mostGames;
	}

	private synchronized void assigned(UUID gameId) {
		games.add(gameId);
		mostGames = Math.max(mostGames, games.size());
	}

	private synchronized void ended(UUID gameId) {
		games.remove(gameId);
	}

	public static Hello hello(String token) {
		return new Hello(Version.current(), "test-client", null, token);
	}

	@Override
	public Flux<Message> apply(Message message) {
		return switch (message) {
			case Hello hello -> Flux.just(new Engines(engines.stream()
				.map(engine -> new EngineDescription(engine, engine + " 1.0", "tests",
						List.of(new UciOption.Spin("Hash", 16, 1, 1024)), null, null, autoJoin, null, FOOTPRINT))
				.toList(), limits == null ? ONE_GAME : limits));
			case Ping ping -> Flux.just(new Pong(ping.nonce()));
			case Assign assign -> {
				startFens.put(assign.gameId(), assign.startFen());
				assigned(assign.gameId());
				yield Flux.just(new Ready(assign.gameId(), assign.color()));
			}
			case Go go -> Flux.just(new BestMove(go.gameId(), go.color(), move(go), 1));
			case End end -> {
				ended(end.gameId());
				yield Flux.empty();
			}
			default -> Flux.empty();
		};
	}

	private synchronized String move(Go go) {
		var board = new Board();
		board.loadFromFen(startFens.get(go.gameId()));
		for (String played : go.moves()) {
			board.doMove(new Move(played, board.getSideToMove()));
		}
		List<Move> legal = board.legalMoves();
		Move move = legal.get(random.nextInt(legal.size()));
		return move.toString();
	}
}
