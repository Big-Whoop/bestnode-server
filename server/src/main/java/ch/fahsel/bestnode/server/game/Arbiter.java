package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.SeatMessage;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.ToLongFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The rules of one game: seats, clocks with lag compensation, legality and the end of the game. A plain
 * state machine without Reactor: {@link GameRunner} feeds it inputs with their arrival times and carries out
 * the steps it returns. One instance per game, created inside the game's subscription.
 */
final class Arbiter {

	private static final Logger LOG = LoggerFactory.getLogger(Arbiter.class);

	/** The most moves an {@code info} may carry in its {@code pv}. */
	static final int MAX_PV = 256;

	/**
	 * The least time between two accepted outputs for the same line. Clients throttle to 100 ms; this keeps a
	 * client that does not from costing the server a PV check per line it sends.
	 */
	static final long MIN_INFO_INTERVAL_MS = 50;

	private final GameSetup setup;

	private final long maxLagCompensationMs;

	private final ToLongFunction<Color> roundTripMs;

	private final Instant startedAt;

	private final Board board = new Board();

	private final List<PlayedMove> moves = new ArrayList<>();

	private final Map<Color, Long> remainingMs = new EnumMap<>(Color.class);

	private final Set<Color> ready = EnumSet.noneOf(Color.class);

	private final Map<Color, Info> latestInfo = new EnumMap<>(Color.class);

	/** The side to move's analysis of the current position, by rank. */
	private final Map<Integer, AnalysisLine> lines = new TreeMap<>();

	/** When each line of the current analysis was last accepted. */
	private final Map<Integer, Long> lineAcceptedAt = new TreeMap<>();

	/** The newest output per line that came too soon after the last one; it still counts for the move. */
	private final Map<Integer, Info> pendingInfo = new TreeMap<>();

	/** Per side, the ponder move of its last {@code bestmove} while it ponders on it. */
	private final Map<Color, Pondering> pondering = new EnumMap<>(Color.class);

	/** The pondering side's analysis of the position after its ponder move, by rank. */
	private final Map<Integer, AnalysisLine> ponderLines = new TreeMap<>();

	/** When each ponder line was last accepted. */
	private final Map<Integer, Long> ponderAcceptedAt = new TreeMap<>();

	private Phase phase = Phase.CREATED;

	private long goSentAt;

	Arbiter(GameSetup setup, ArbiterProperties properties, ToLongFunction<Color> roundTripMs, Instant startedAt) {
		this.setup = setup;
		this.maxLagCompensationMs = properties.maxLagCompensation().toMillis();
		this.roundTripMs = roundTripMs;
		this.startedAt = startedAt;
		board.loadFromFen(setup.startFen());
		remainingMs.put(Color.WHITE, setup.timeControl().initialMs());
		remainingMs.put(Color.BLACK, setup.timeControl().initialMs());
	}

	/** Handles one input that arrived at {@code now} (milliseconds, the clock of the game's scheduler). */
	Step on(Input input, long now) {
		if (phase == Phase.FINISHED) {
			return Step.NOTHING;
		}
		return switch (input) {
			case Input.Start start -> start();
			case Input.GoSent goSent -> goSent(now);
			case Input.FromSeat(Color color, SeatMessage message) -> fromSeat(color, message, now);
			case Input.Disconnected(Color color) -> phase == Phase.CREATED ? notStarted(color)
					: finish(Result.winner(color.opponent()), Termination.ABANDONED,
							color.name().toLowerCase() + "'s client lost its connection", List.of());
			case Input.ReadyTimedOut timedOut -> readyTimedOut();
			case Input.DeadlineReached(int ply) -> ply == moves.size() && phase == Phase.AWAITING_MOVE
					? flagFell(sideToMove(), true) : Step.NOTHING;
			case Input.Aborted(Color loser, String reason) -> loser == null
					? finish(null, Termination.ABORTED, reason, List.of())
					: finish(Result.winner(loser.opponent()), Termination.ABANDONED, reason, List.of());
		};
	}

	/** The latest search output of a side, if any. */
	Info latestInfo(Color color) {
		return latestInfo.get(color);
	}

	private Step start() {
		phase = Phase.AWAITING_READY;
		var control = setup.timeControl();
		List<Outgoing> messages = List.of(new Outgoing(Color.WHITE, assign(Color.WHITE)),
				new Outgoing(Color.BLACK, assign(Color.BLACK)));
		var started = new GameEvent.GameStarted(setup.id(), GameHeader.of(setup, startedAt));
		return new Step(messages, List.of(started), false, null, null);
	}

	private Assign assign(Color color) {
		return new Assign(setup.id(), color, setup.player(color).engine().name(), setup.startFen(),
				setup.timeControl(), setup.player(color.opponent()).displayName(), setup.multiPv(), setup.ponder(),
				setup.event(), setup.round());
	}

	private Step fromSeat(Color color, SeatMessage message, long now) {
		return switch (message) {
			case Ready r -> ready(color);
			case BestMove bestMove -> bestMove(color, bestMove, now);
			case Info info -> info(color, info, now);
			case End end -> finish(Result.winner(color.opponent()), Termination.ABANDONED,
					color.name().toLowerCase() + "'s engine failed: " + printable(end.reason()), List.of());
			default -> ignore(color, message, "is not a message a client sends");
		};
	}

	private Step ready(Color color) {
		if (phase != Phase.AWAITING_READY || !ready.add(color)) {
			return ignore(color, "ready", "was not awaited");
		}
		if (ready.size() < 2) {
			return Step.NOTHING;
		}
		phase = Phase.AWAITING_MOVE;
		return go();
	}

	private Step go() {
		Color color = sideToMove();
		var control = setup.timeControl();
		var go = new Go(setup.id(), color, moves.stream().map(PlayedMove::uci).toList(), remainingMs.get(Color.WHITE),
				remainingMs.get(Color.BLACK), control.incrementMs(), control.incrementMs());
		return new Step(List.of(new Outgoing(color, go)), List.of(), true, null, null);
	}

	private Step goSent(long now) {
		goSentAt = now;
		long allowance = Math.min(roundTripMs.applyAsLong(sideToMove()), maxLagCompensationMs);
		return new Step(List.of(), List.of(), false, new Deadline(moves.size(), remainingMs.get(sideToMove()) + allowance),
				null);
	}

	private Step bestMove(Color color, BestMove bestMove, long now) {
		if (phase != Phase.AWAITING_MOVE || color != sideToMove()) {
			return ignore(color, bestMove, "is out of turn");
		}
		long elapsed = Math.max(0, now - goSentAt);
		long engineTime = Math.max(0, bestMove.engineTimeMs());
		long credit = Math.max(0, Math.min(Math.min(roundTripMs.applyAsLong(color), elapsed - engineTime),
				maxLagCompensationMs));
		long charged = elapsed - credit;
		long remaining = remainingMs.get(color);
		if (charged > remaining) {
			return flagFell(color, false);
		}
		String uci = bestMove.move();
		if (!Notation.isUciMove(uci)) {
			return finish(Result.winner(color.opponent()), Termination.RULES_INFRACTION,
					color.name().toLowerCase() + " sent a move that is not UCI notation", List.of());
		}
		Move move = new Move(uci, board.getSideToMove());
		if (!board.legalMoves().contains(move)) {
			return finish(Result.winner(color.opponent()), Termination.RULES_INFRACTION,
					color.name().toLowerCase() + " played the illegal move " + uci, List.of());
		}
		String fenBefore = board.getFen();
		// Engines often print their deepest line just before bestmove; one that was held back still counts.
		pendingInfo.forEach((rank, pending) -> PvLines.line(fenBefore, pending)
			.ifPresent(line -> lines.put(rank, line)));
		pendingInfo.clear();
		String san = PvLines.san(fenBefore, move);
		board.doMove(move);
		pondering.clear();
		ponderLines.clear();
		ponderAcceptedAt.clear();
		ponderOn(color, bestMove.ponder());
		long after = remaining - charged + setup.timeControl().incrementMs();
		remainingMs.put(color, after);
		Analysis analysis = lines.isEmpty() ? null : new Analysis(moves.size(), color, List.copyOf(lines.values()));
		lines.clear();
		lineAcceptedAt.clear();
		var played = new PlayedMove(uci, san, after, charged, credit, analysis);
		moves.add(played);
		LOG.info("Game {} ply {}: {} {} in {} ms (credit {} ms), {} ms left", setup.id(), moves.size(),
				color.name().toLowerCase(), uci, charged, credit, after);
		var made = new GameEvent.MoveMade(setup.id(), moves.size(), color, played, board.getFen(),
				remainingMs.get(Color.WHITE), remainingMs.get(Color.BLACK));
		Step end = gameEnd(color, made);
		if (end != null) {
			return end;
		}
		Step go = go();
		return new Step(go.messages(), List.of(made), true, null, null);
	}

	private Step gameEnd(Color mover, GameEvent made) {
		if (board.isMated()) {
			return finish(Result.winner(mover), Termination.NORMAL, "checkmate", List.of(made));
		}
		if (board.isStaleMate()) {
			return finish(Result.DRAW, Termination.NORMAL, "stalemate", List.of(made));
		}
		if (board.isInsufficientMaterial()) {
			return finish(Result.DRAW, Termination.NORMAL, "insufficient material", List.of(made));
		}
		if (board.isRepetition(3)) {
			return finish(Result.DRAW, Termination.NORMAL, "threefold repetition", List.of(made));
		}
		if (board.getHalfMoveCounter() >= 100) {
			return finish(Result.DRAW, Termination.NORMAL, "fifty-move rule", List.of(made));
		}
		return null;
	}

	private Step info(Color color, Info info, long now) {
		if (phase == Phase.CREATED) {
			return ignore(color, info, "came before the game started");
		}
		boolean valid = info.pv().size() <= MAX_PV && info.pv().stream().allMatch(Notation::isUciMove)
				&& notNegative(info.ply()) && notNegative(info.depth()) && notNegative(info.selDepth())
				&& notNegative(info.nodes()) && notNegative(info.nps()) && notNegative(info.timeMs())
				&& (info.multiPv() == null || info.multiPv() >= 1);
		if (!valid) {
			return ignore(color, info, "is not valid");
		}
		LOG.debug("Game {} {}: {}", setup.id(), color.name().toLowerCase(), info);
		if (info.pondering()) {
			return ponderAnalysis(color, info, now);
		}
		latestInfo.put(color, info);
		return analysis(color, info, now);
	}

	/** Remembers the mover's ponder move, if the game ponders and the move is legal in the new position. */
	private void ponderOn(Color color, String ponder) {
		if (!setup.ponder() || ponder == null || !Notation.isUciMove(ponder)) {
			return;
		}
		Move move = new Move(ponder, board.getSideToMove());
		if (!board.legalMoves().contains(move)) {
			return;
		}
		String fen = board.getFen();
		var after = new Board();
		after.loadFromFen(fen);
		after.doMove(move);
		pondering.put(color, new Pondering(moves.size() + 2, ponder, PvLines.san(fen, move), after.getFen()));
	}

	/**
	 * Adds output made while pondering to the pondering side's analysis of the position after its ponder move.
	 * Only the side that just moved ponders, only on the ponder move it named, and only while that move has not
	 * been answered.
	 */
	private Step ponderAnalysis(Color color, Info info, long now) {
		Pondering ponder = pondering.get(color);
		int rank = info.multiPv() == null ? 1 : info.multiPv();
		if (phase != Phase.AWAITING_MOVE || ponder == null || color == sideToMove() || info.ply() == null
				|| info.ply() != ponder.ply() || rank > setup.multiPv()) {
			return Step.NOTHING;
		}
		Long last = ponderAcceptedAt.get(rank);
		if (last != null && now - last < MIN_INFO_INTERVAL_MS) {
			return Step.NOTHING;
		}
		var line = PvLines.line(ponder.fen(), info);
		if (line.isEmpty()) {
			return Step.NOTHING;
		}
		ponderLines.put(rank, line.get());
		ponderAcceptedAt.put(rank, now);
		var analysis = new Analysis(ponder.ply(), color, List.copyOf(ponderLines.values()));
		return new Step(List.of(),
				List.of(new GameEvent.PonderReceived(setup.id(), color, ponder.uci(), ponder.san(), analysis)), false,
				null, null);
	}

	/**
	 * Adds the output to the side to move's analysis of the current position. Output for another position or
	 * from the side not to move, lines beyond the game's MultiPV and lines without a legal move are dropped.
	 */
	private Step analysis(Color color, Info info, long now) {
		int rank = info.multiPv() == null ? 1 : info.multiPv();
		if (phase != Phase.AWAITING_MOVE || color != sideToMove() || info.ply() == null || info.ply() != moves.size()
				|| rank > setup.multiPv()) {
			return Step.NOTHING;
		}
		Long last = lineAcceptedAt.get(rank);
		if (last != null && now - last < MIN_INFO_INTERVAL_MS) {
			pendingInfo.put(rank, info);
			return Step.NOTHING;
		}
		pendingInfo.remove(rank);
		var line = PvLines.line(board.getFen(), info);
		if (line.isEmpty()) {
			return Step.NOTHING;
		}
		lines.put(rank, line.get());
		lineAcceptedAt.put(rank, now);
		var analysis = new Analysis(moves.size(), color, List.copyOf(lines.values()));
		return new Step(List.of(), List.of(new GameEvent.InfoReceived(setup.id(), info, analysis)), false, null, null);
	}

	private Step readyTimedOut() {
		if (phase != Phase.AWAITING_READY) {
			return Step.NOTHING;
		}
		if (ready.isEmpty()) {
			return finish(null, Termination.ABANDONED, "neither engine got ready in time", List.of());
		}
		Color late = ready.contains(Color.WHITE) ? Color.BLACK : Color.WHITE;
		return finish(Result.winner(late.opponent()), Termination.ABANDONED,
				late.name().toLowerCase() + "'s engine did not get ready in time", List.of());
	}

	/** A client left before anything was assigned: the game never began and is not stored. */
	private Step notStarted(Color color) {
		phase = Phase.FINISHED;
		LOG.info("Game {} not started: {}'s client left before the assignment", setup.id(), color.name().toLowerCase());
		var finished = new FinishedGame(setup, null, Termination.ABANDONED,
				color.name().toLowerCase() + "'s client left before the game started", List.of(), startedAt,
				Instant.now(), false);
		return new Step(List.of(), List.of(), false, null, finished);
	}

	/** The side's flag fell; {@code thinking} when it fell while the engine was still searching. */
	private Step flagFell(Color color, boolean thinking) {
		boolean opponentCanMate = hasMatingMaterial(color.opponent());
		Result result = opponentCanMate ? Result.winner(color.opponent()) : Result.DRAW;
		String reason = color.name().toLowerCase() + "'s flag fell"
				+ (opponentCanMate ? "" : ", and " + color.opponent().name().toLowerCase() + " cannot mate");
		remainingMs.put(color, 0L);
		Step end = finish(result, Termination.TIME_FORFEIT, reason, List.of());
		List<Outgoing> messages = new ArrayList<>();
		if (thinking) {
			messages.add(new Outgoing(color, new Stop(setup.id(), color)));
		}
		messages.addAll(end.messages());
		return new Step(messages, end.events(), false, null, end.finished());
	}

	/** A lone king, king and knight, or king and bishop cannot mate; everything else counts as able to. */
	private boolean hasMatingMaterial(Color color) {
		Side side = side(color);
		long heavyOrPawns = board.getBitboard(Piece.make(side, PieceType.PAWN))
				| board.getBitboard(Piece.make(side, PieceType.ROOK))
				| board.getBitboard(Piece.make(side, PieceType.QUEEN));
		long minors = board.getBitboard(Piece.make(side, PieceType.KNIGHT))
				| board.getBitboard(Piece.make(side, PieceType.BISHOP));
		return heavyOrPawns != 0 || Long.bitCount(minors) >= 2;
	}

	private Step finish(Result result, Termination termination, String reason, List<GameEvent> before) {
		phase = Phase.FINISHED;
		LOG.info("Game {} ended: {} ({}, {})", setup.id(), result == null ? "not counted" : result.pgn(),
				termination.pgn(), reason);
		List<Outgoing> messages = List.of(
				new Outgoing(Color.WHITE, new End(setup.id(), Color.WHITE, result, termination, reason)),
				new Outgoing(Color.BLACK, new End(setup.id(), Color.BLACK, result, termination, reason)));
		List<GameEvent> events = new ArrayList<>(before);
		events.add(new GameEvent.GameEnded(setup.id(), result, termination, reason, remainingMs.get(Color.WHITE),
				remainingMs.get(Color.BLACK)));
		var finished = new FinishedGame(setup, result, termination, reason, moves, startedAt, Instant.now(), true);
		return new Step(messages, events, false, null, finished);
	}

	private Step ignore(Color color, Object what, String why) {
		LOG.warn("Game {}: ignored {} from {}, it {}", setup.id(), what, color.name().toLowerCase(), why);
		return Step.NOTHING;
	}

	private Color sideToMove() {
		return board.getSideToMove() == Side.WHITE ? Color.WHITE : Color.BLACK;
	}

	private static Side side(Color color) {
		return color == Color.WHITE ? Side.WHITE : Side.BLACK;
	}

	/** Text from a client, made safe for logs and PGN: no control characters, at most 200 characters. */
	static String printable(String text) {
		if (text == null) {
			return "no reason given";
		}
		String clean = text.replaceAll("\\p{Cntrl}", " ").strip();
		return clean.length() > 200 ? clean.substring(0, 200) + "…" : clean;
	}

	private static boolean notNegative(Number number) {
		return number == null || number.longValue() >= 0;
	}

	private enum Phase {
		CREATED, AWAITING_READY, AWAITING_MOVE, FINISHED
	}

	/** What the arbiter reacts to. */
	sealed interface Input {

		/** The game begins: assign the seats. */
		record Start() implements Input {
		}

		/** The {@code go} of the last step was written. */
		record GoSent() implements Input {
		}

		/** A client's message about one of the game's seats. */
		record FromSeat(Color color, SeatMessage message) implements Input {
		}

		/** A seat's client lost its connection. */
		record Disconnected(Color color) implements Input {
		}

		/** {@code ready-timeout} has passed since the start. */
		record ReadyTimedOut() implements Input {
		}

		/** The flag of the side to move at {@code ply} fell, unless a move came first. */
		record DeadlineReached(int ply) implements Input {
		}

		/** The server stops the game: {@code loser} loses by abandonment, or without one the game does not count. */
		record Aborted(Color loser, String reason) implements Input {
		}
	}

	/**
	 * A side's ponder move while it ponders.
	 *
	 * @param ply the number of moves played once the ponder move is played
	 * @param uci the ponder move
	 * @param san the ponder move in SAN
	 * @param fen the position after the ponder move
	 */
	private record Pondering(int ply, String uci, String san, String fen) {
	}

	/** A message for the client of a seat. */
	record Outgoing(Color to, SeatMessage message) {
	}

	/** When the flag of the side to move falls, counted from the moment {@code go} was written. */
	record Deadline(int ply, long afterMs) {
	}

	/**
	 * What to do after an input.
	 *
	 * @param messages to send, in this order
	 * @param events to publish
	 * @param goSent whether a {@code go} is among the messages, so that the time it was written is wanted
	 * @param deadline the new deadline of the side to move, or {@code null}
	 * @param finished the game, if it has ended
	 */
	record Step(List<Outgoing> messages, List<GameEvent> events, boolean goSent, Deadline deadline,
			FinishedGame finished) {

		static final Step NOTHING = new Step(List.of(), List.of(), false, null, null);
	}
}
