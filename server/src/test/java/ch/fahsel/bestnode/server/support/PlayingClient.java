package ch.fahsel.bestnode.server.support;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Engines;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Hello;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Ping;
import ch.fahsel.bestnode.protocol.Pong;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.UciOption;
import ch.fahsel.bestnode.protocol.Version;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.move.Move;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import reactor.core.publisher.Flux;

/**
 * The answers of a well-behaved client with one engine that plays random legal moves: engines after the
 * server's hello, pong, ready, bestmove.
 */
public final class PlayingClient implements Function<Message, Flux<Message>> {

	private final String engine;

	private final Random random;

	private final Map<UUID, String> startFens = new ConcurrentHashMap<>();

	public PlayingClient(String engine, long seed) {
		this.engine = engine;
		this.random = new Random(seed);
	}

	public static Hello hello(String token) {
		return new Hello(Version.current(), "test-client", null, token);
	}

	@Override
	public Flux<Message> apply(Message message) {
		return switch (message) {
			case Hello hello -> Flux.just(new Engines(List.of(new EngineDescription(engine, engine + " 1.0", "tests",
					List.of(new UciOption.Spin("Hash", 16, 1, 1024))))));
			case Ping ping -> Flux.just(new Pong(ping.nonce()));
			case Assign assign -> {
				startFens.put(assign.gameId(), assign.startFen());
				yield Flux.just(new Ready(assign.gameId(), assign.color()));
			}
			case Go go -> Flux.just(new BestMove(go.gameId(), go.color(), move(go), 1));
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
