package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Hold;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.SeatMessage;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.tablebase.SyzygyTablebase;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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

	/** The endgame tables for the tablebase rule (F16). */
	private final TablebaseProbe tablebase;

	/** The position now, under the game's rules. */
	private final Position board;

	private final List<PlayedMove> moves = new ArrayList<>();

	/** The moves as the adjudication rules see them (F15). */
	private final List<Adjudicator.Ply> plies = new ArrayList<>();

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

	/** The sides whose client is away: lost its connection, or was away when the game began (F12). */
	private final Set<Color> absent = EnumSet.noneOf(Color.class);

	/** The absent sides whose client is back and has been assigned again, until it is ready. */
	private final Set<Color> rejoining = EnumSet.noneOf(Color.class);

	/** Per side, its tolerance budget for moves reported late (F12). */
	private final Map<Color, Long> budgetMs = new EnumMap<>(Color.class);

	/** Per side, what its clock gained with the opponent's last move, for the opponent being late (F12). */
	private final Map<Color, Long> receivedMs = new EnumMap<>(Color.class);

	/** Whether the tournament is paused after current moves (F24): the game is held once the move under way is made. */
	private boolean frozen;

	/** Whether the held game goes on without the sides that are away, which were so before the pause (F53). */
	private boolean withoutAway;

	private final long afterHoldMs;

	/** The sides that have not moved since the last hold: their next move has the allowance of F53. */
	private final Set<Color> afterHold = EnumSet.noneOf(Color.class);

	/** The sides whose client ended its seat while the game was held: they get a fresh engine when it goes on (F24). */
	private final Set<Color> released = EnumSet.noneOf(Color.class);

	/** The game as written when a restart found it held, to continue as the same game (F24), or {@code null}. */
	private final RunningGame restored;

	/** The stretches the game was held, and when the current one began (F24). */
	private final List<GamePause> pauses = new ArrayList<>();

	private Instant heldSince;

	/** Per side, what each of its moves adds to its budget: its time control's (F35). */
	private final Map<Color, Long> gainMs = new EnumMap<>(Color.class);

	/** Per side, the most its budget holds. */
	private final Map<Color, Long> capMs = new EnumMap<>(Color.class);

	/** Per side, the clock moves it has played, in this game and the parts it continues: its stage (F35). */
	private final Map<Color, Integer> clockMoves = new EnumMap<>(Color.class);

	private Phase phase = Phase.CREATED;

	/** Whether the first {@code go} waits for {@link Input.Released}: the spectators following into the game. */
	private boolean held;

	private long goSentAt;

	/** The ply whose clock runs since {@link #goSentAt}, or -1 before the first {@code go}. */
	private int clockPly = -1;

	/**
	 * When the engine of the side to move got its {@code go}, which its engine time counts from: when {@code go} was
	 * written, or, for a side that was away when its clock started, when it got {@code go} after it was back (F12).
	 */
	private long engineGoAt;

	/** The ply {@link #engineGoAt} is for, or -1. */
	private int engineGoPly = -1;

	/** When the first clock started, which the game's duration counts from, or {@code null} before. */
	private Instant playStartedAt;

	Arbiter(GameSetup setup, ArbiterProperties properties, ToLongFunction<Color> roundTripMs, Instant startedAt) {
		this(setup, properties, roundTripMs, startedAt, false);
	}

	/**
	 * An arbiter whose first {@code go}, when {@code held}, waits for {@link Input.Released} as well as for the
	 * engines.
	 */
	Arbiter(GameSetup setup, ArbiterProperties properties, ToLongFunction<Color> roundTripMs, Instant startedAt,
			boolean held) {
		this(setup, properties, roundTripMs, startedAt, held, TablebaseProbe.NONE);
	}

	/** An arbiter that asks {@code tablebase} for the tablebase rule of its game (F16). */
	Arbiter(GameSetup setup, ArbiterProperties properties, ToLongFunction<Color> roundTripMs, Instant startedAt,
			boolean held, TablebaseProbe tablebase) {
		this(setup, properties, roundTripMs, startedAt, held, tablebase, null);
	}

	/**
	 * An arbiter that continues {@code restored}, a game a restart found held by an admin's pause, as the same game
	 * (F24); {@code null} for a new game.
	 */
	Arbiter(GameSetup setup, ArbiterProperties properties, ToLongFunction<Color> roundTripMs, Instant startedAt,
			boolean held, TablebaseProbe tablebase, RunningGame restored) {
		this.setup = setup;
		this.restored = restored;
		this.tablebase = tablebase;
		this.held = held;
		this.maxLagCompensationMs = properties.maxLagCompensation().toMillis();
		this.afterHoldMs = properties.afterHold().toMillis();
		this.roundTripMs = roundTripMs;
		this.startedAt = startedAt;
		// A game written with engine moves but without the start of its clock was written before it was kept: it counts
		// from its assignment, as it did then. Book moves are played before the first clock (F19).
		if (restored == null || restored.playStartedAt() != null
				|| restored.moves().stream().allMatch(PlayedMove::book)) {
			this.playStartedAt = restored == null ? null : restored.playStartedAt();
		}
		else {
			this.playStartedAt = restored.startedAt();
		}
		board = Position.of(setup.startFen(), setup.variant());
		remainingMs.put(Color.WHITE, setup.startMs(Color.WHITE));
		remainingMs.put(Color.BLACK, setup.startMs(Color.BLACK));
		var tolerance = properties.tolerance();
		for (Color color : Color.values()) {
			long gain = tolerance.gainMs(setup.timeControl(color));
			gainMs.put(color, gain);
			capMs.put(color, gain * tolerance.cap());
			budgetMs.put(color, gain * tolerance.start());
			receivedMs.put(color, 0L);
			clockMoves.put(color, setup.startClockMoves(color));
		}
	}

	/** Handles one input that arrived at {@code now} (milliseconds, the clock of the game's scheduler). */
	Step on(Input input, long now) {
		if (phase == Phase.FINISHED) {
			return Step.NOTHING;
		}
		return switch (input) {
			case Input.Start start -> start(now);
			case Input.GoSent goSent -> goSent(now);
			case Input.FromSeat(Color color, SeatMessage message) -> fromSeat(color, message, now);
			case Input.Disconnected(Color color) -> away(color, now);
			case Input.Returned(Color color) -> returned(color);
			case Input.Interrupted(String reason) -> interrupt(reason);
			case Input.ReadyTimedOut timedOut -> readyTimedOut();
			case Input.Released released -> released(now);
			case Input.Freeze(Holding holding) -> freeze(holding, now);
			case Input.DeadlineReached(int ply) -> ply == moves.size() && phase == Phase.AWAITING_MOVE
					? flagFell(sideToMove(), true) : Step.NOTHING;
			case Input.Aborted(Color loser, String reason) -> loser == null
					? finish(null, Termination.ABORTED, reason, List.of())
					: finish(Result.winner(loser.opponent()), Termination.ABANDONED, reason, List.of());
		};
	}

	/** The moves played so far, book moves included. */
	int movesPlayed() {
		return moves.size();
	}

	/** The latest search output of a side, if any. */
	Info latestInfo(Color color) {
		return latestInfo.get(color);
	}

	/**
	 * Assigns the seats of the sides that are there; a side that is away is assigned when it is back (F12). When both
	 * are away, nobody needs to get ready: white's clock starts once the game is no longer held for its followers.
	 */
	private Step start(long now) {
		if (restored != null) {
			return restore();
		}
		phase = Phase.AWAITING_READY;
		List<Outgoing> messages = new ArrayList<>();
		List<GameEvent> events = new ArrayList<>(List.of(
				new GameEvent.GameStarted(setup.id(), GameHeader.of(setup, startedAt), budgetMs.get(Color.WHITE),
						setup.white().features(), setup.black().features())));
		playBook(events);
		for (Color color : Color.values()) {
			if (absent.contains(color)) {
				events.add(new GameEvent.SeatAway(setup.id(), color));
			}
			else {
				messages.add(new Outgoing(color, assign(color)));
			}
		}
		if (readyToPlay()) {
			Step go = play(now);
			return new Step(go.messages(), concat(events, go.events()), go.goSent(), go.deadline(), go.finished());
		}
		return new Step(messages, events, false, null, null);
	}

	/**
	 * Plays the opening's book moves (F19) before any engine moves: without clocks, scores or lag, so that the engines
	 * get them in {@code go} as moves of the game. A move that is not legal ends the book there; the book was checked
	 * when it was uploaded, so that does not happen.
	 */
	private void playBook(List<GameEvent> events) {
		for (String uci : setup.bookMoves()) {
			if (!board.isLegal(uci)) {
				LOG.warn("Game {}: the book move {} is not legal in {}; the engines play from here", setup.id(), uci,
						board.fen());
				return;
			}
			Color mover = sideToMove();
			String san = board.san(uci);
			int moveNumber = board.moveNumber();
			board.play(uci);
			var played = PlayedMove.book(uci, san, remainingMs.get(mover));
			moves.add(played);
			plies.add(new Adjudicator.Ply(mover, moveNumber, null, board.halfMoveClock() > 0));
			events.add(new GameEvent.MoveMade(setup.id(), moves.size(), mover, played, board.fen(),
					remainingMs.get(Color.WHITE), remainingMs.get(Color.BLACK), budgetMs.get(Color.WHITE),
					budgetMs.get(Color.BLACK)));
		}
		if (!setup.bookMoves().isEmpty()) {
			LOG.info("Game {}: {} book moves of {} #{} played", setup.id(), moves.size(), setup.opening().book(),
					setup.opening().number());
		}
	}

	private Assign assign(Color color) {
		return new Assign(setup.id(), color, setup.player(color).engine().name(), setup.startFen(),
				setup.timeControl(), setup.player(color.opponent()).label(), setup.multiPv(), setup.ponder(),
				setup.event(), setup.round(), setup.whiteStartMs(), setup.blackStartMs(),
				setup.variant() == Variant.STANDARD ? null : setup.variant(),
				setup.player(color).autoJoined() ? Boolean.TRUE : null, setup.blackTimeControl());
	}

	private Step fromSeat(Color color, SeatMessage message, long now) {
		return switch (message) {
			case Ready r -> ready(color, now);
			case BestMove bestMove -> bestMove(color, bestMove, now);
			case Info info -> info(color, info, now);
			case End end when phase == Phase.HELD -> release(color, end);
			case End end -> finish(Result.winner(color.opponent()), Termination.ABANDONED,
					color.name().toLowerCase() + "'s engine failed: " + printable(end.reason()), List.of());
			default -> ignore(color, message, "is not a message a client sends");
		};
	}

	private Step ready(Color color, long now) {
		if (rejoining.remove(color)) {
			return back(color, now);
		}
		if (phase != Phase.AWAITING_READY || !ready.add(color)) {
			return ignore(color, "ready", "was not awaited");
		}
		return readyToPlay() ? play(now) : Step.NOTHING;
	}

	/**
	 * Whether every side is ready or away, and the game is no longer held for its followers: a side that is away
	 * does not hold up the game (F12), even when both are away and only the clocks decide.
	 */
	private boolean readyToPlay() {
		return !held && ready.size() + absent.size() >= 2;
	}

	/** The game need no longer wait for its followers; it starts if its engines are ready. */
	private Step released(long now) {
		held = false;
		return phase == Phase.AWAITING_READY && readyToPlay() ? play(now) : Step.NOTHING;
	}

	private Step play(long now) {
		if (frozen) {
			return hold(List.of());
		}
		phase = Phase.AWAITING_MOVE;
		return go(now);
	}

	/**
	 * Sends the side to move {@code go}. When its client is away, its clock starts all the same, as if {@code go}
	 * had been written now, and it gets {@code go} when it is back.
	 */
	private Step go(long now) {
		Color color = sideToMove();
		List<GameEvent> events = new ArrayList<>();
		if (playStartedAt == null) {
			// The first clock starts: the duration counts from here, not from the assignment.
			playStartedAt = Instant.now();
			events.add(new GameEvent.PlayStarted(setup.id(), playStartedAt));
		}
		if (absent.contains(color)) {
			goSentAt = now;
			clockPly = moves.size();
			return new Step(List.of(), events, false, deadline(color), null);
		}
		return new Step(List.of(new Outgoing(color, goMessage(color, 0))), events, true, null, null);
	}

	/** {@code before}, then what {@code then} brings. */
	private static List<GameEvent> concat(List<GameEvent> before, List<GameEvent> then) {
		List<GameEvent> all = new ArrayList<>(before);
		all.addAll(then);
		return all;
	}

	/** {@code go} for the side to move, whose clock has already run for {@code elapsedMs}. */
	private Go goMessage(Color color, long elapsedMs) {
		long white = Math.max(0, remainingMs.get(Color.WHITE) - (color == Color.WHITE ? elapsedMs : 0));
		long black = Math.max(0, remainingMs.get(Color.BLACK) - (color == Color.BLACK ? elapsedMs : 0));
		List<String> played = moves.stream().map(PlayedMove::uci).toList();
		TimeControl control = setup.timeControl(color);
		if (control.isMoveTime()) {
			// F35: the time left of this move, at least 1 ms: a side back after its move time may still move within
			// its lag allowance and budget, and UCI has no movetime 0; the clock fields mean nothing
			return new Go(setup.id(), color, played, white, black, 0, 0, null,
					Math.max(1, color == Color.WHITE ? white : black));
		}
		return new Go(setup.id(), color, played, white, black, increment(Color.WHITE), increment(Color.BLACK),
				control.at(clockMoves.get(color)).movesToGo(), null);
	}

	/** The increment of the stage {@code color} is in (F35); 0 with time per move. */
	private long increment(Color color) {
		TimeControl control = setup.timeControl(color);
		if (control.isMoveTime()) {
			return 0;
		}
		return control.stages().get(control.at(clockMoves.get(color)).index()).incrementMs();
	}

	/**
	 * When the side's flag falls: its time, the lag allowance of ADR 0014 and its tolerance budget (F12), so that a
	 * move reported late within the budget is not too late; after a hold also F53's allowance.
	 */
	private Deadline deadline(Color color) {
		long allowance = Math.min(roundTripMs.applyAsLong(color), maxLagCompensationMs);
		return new Deadline(moves.size(), remainingMs.get(color) + allowance + budgetMs.get(color)
				+ (afterHold.contains(color) ? afterHoldMs : 0));
	}

	/**
	 * A side's client is away (F12): the game goes on, the side's clock runs as always when it is to move, and only
	 * its flag decides. Before the start the side is simply not assigned until it is back.
	 */
	private Step away(Color color, long now) {
		boolean ready = this.ready.remove(color);
		absent.add(color);
		rejoining.remove(color);
		if (phase == Phase.CREATED) {
			LOG.info("Game {}: {}'s client is away at the start", setup.id(), color.name().toLowerCase());
			return new Step(List.of(), List.of(), false, null, null, new Away(color));
		}
		LOG.info("Game {}: {}'s client lost its connection; its clock decides", setup.id(), color.name().toLowerCase());
		List<GameEvent> events = List.of(new GameEvent.SeatAway(setup.id(), color));
		// A side that was ready and is now away no longer holds up the start, nor does one that never was.
		if (phase == Phase.AWAITING_READY && !ready && readyToPlay()) {
			Step go = play(now);
			return new Step(go.messages(), concat(events, go.events()), go.goSent(), go.deadline(), null,
					new Away(color));
		}
		if (phase == Phase.HELD && withoutAway) {
			// the game waited only for this side's engine
			Step on = goOn(now, events);
			return new Step(on.messages(), on.events(), on.goSent(), on.deadline(), null, new Away(color));
		}
		return new Step(List.of(), events, false, null, null, new Away(color));
	}

	/** An absent side's client is back and holds the seat again: assign it, and wait for its {@code ready}. */
	private Step returned(Color color) {
		if (!absent.contains(color)) {
			return Step.NOTHING;
		}
		rejoining.add(color);
		LOG.info("Game {}: {}'s client is back", setup.id(), color.name().toLowerCase());
		return new Step(List.of(new Outgoing(color, assign(color))), List.of(), false, null, null);
	}

	/**
	 * The returned side's engine is ready: the game goes on. If it is to move, it gets {@code go} with its clock as
	 * it is now; its half-move is still measured from the {@code go} its clock started with.
	 */
	private Step back(Color color, long now) {
		absent.remove(color);
		List<GameEvent> events = List.of(new GameEvent.SeatBack(setup.id(), color));
		if (phase == Phase.HELD) {
			released.remove(color);
			ready.add(color);
			if (frozen) {
				return new Step(List.of(new Outgoing(color, new Hold(setup.id(), color))), events, false, null, null);
			}
			return goOn(now, events);
		}
		if (phase == Phase.AWAITING_READY) {
			ready.add(color);
			if (!readyToPlay()) {
				return new Step(List.of(), events, false, null, null);
			}
			Step go = play(now);
			return new Step(go.messages(), concat(events, go.events()), go.goSent(), go.deadline(), null);
		}
		if (phase != Phase.AWAITING_MOVE || color != sideToMove()) {
			return new Step(List.of(), events, false, null, null);
		}
		var go = goMessage(color, Math.max(0, now - goSentAt));
		if (engineGoPly != moves.size()) {
			// Its engine never had this go: its engine time counts from now, the time before is its clock's alone.
			engineGoAt = now;
			engineGoPly = moves.size();
		}
		return new Step(List.of(new Outgoing(color, go)), events, false, null, null);
	}

	private Step goSent(long now) {
		goSentAt = now;
		clockPly = moves.size();
		engineGoAt = now;
		engineGoPly = moves.size();
		return new Step(List.of(), List.of(), false, deadline(sideToMove()), null);
	}

	private Step bestMove(Color color, BestMove bestMove, long now) {
		if (phase != Phase.AWAITING_MOVE || color != sideToMove()) {
			return ignore(color, bestMove, "is out of turn");
		}
		long elapsed = Math.max(0, now - goSentAt);
		// What the engine's own time is compared with: the same, unless the side was away when its clock started.
		long measured = engineGoPly == moves.size() ? Math.max(0, now - engineGoAt) : elapsed;
		long engineTime = Math.max(0, bestMove.engineTimeMs());
		long credit = Math.max(0, Math.min(Math.min(roundTripMs.applyAsLong(color), measured - engineTime),
				maxLagCompensationMs));
		// F53: after a hold the server itself may be slow; its delay is credited like the network's
		if (afterHold.remove(color)) {
			credit += Math.min(Math.max(0, measured - engineTime - credit), afterHoldMs);
		}
		// F12: the disagreement beyond the lag credit is paid from the budget as far as it reaches.
		long budget = budgetMs.get(color);
		long remaining = remainingMs.get(color);
		// F35: with time per move there is no time left over to absorb an engine that overruns its move time by a
		// little, so the budget pays whatever goes beyond the move time, whoever is to blame for it.
		long late = setup.timeControl(color).isMoveTime() ? Math.max(0, elapsed - credit - remaining)
				: Math.max(0, measured - engineTime - credit);
		long tolerance = Math.min(late, budget);
		long charged = elapsed - credit - tolerance;
		budgetMs.put(color, budget - tolerance);
		if (charged > remaining) {
			return flagFell(color, false);
		}
		String uci = bestMove.move();
		if (!Notation.isUciMove(uci)) {
			return finish(Result.winner(color.opponent()), Termination.RULES_INFRACTION,
					color.name().toLowerCase() + " sent a move that is not UCI notation", List.of());
		}
		if (!board.isLegal(uci)) {
			return finish(Result.winner(color.opponent()), Termination.RULES_INFRACTION,
					color.name().toLowerCase() + " played the illegal move " + uci, List.of());
		}
		// Engines often print their deepest line just before bestmove; one that was held back still counts.
		pendingInfo.forEach((rank, pending) -> PvLines.line(board, pending).ifPresent(line -> lines.put(rank, line)));
		pendingInfo.clear();
		String san = board.san(uci);
		int moveNumber = board.moveNumber();
		board.play(uci);
		pondering.clear();
		ponderLines.clear();
		ponderAcceptedAt.clear();
		ponderOn(color, bestMove.ponder());
		// What the side paid first takes back what it received with the opponent's last move; the rest is the
		// opponent's, so that each side gains only by the other's lateness.
		TimeControl control = setup.timeControl(color);
		int clockMove = clockMoves.get(color);
		long takenBack;
		long given;
		long after;
		if (control.isMoveTime()) {
			// F35: the next move has its whole time again; there is no clock to give to or take back from
			takenBack = 0;
			given = 0;
			after = control.moveTimeMs();
		}
		else {
			takenBack = Math.min(Math.min(tolerance, receivedMs.get(color)), remaining - charged);
			given = setup.timeControl(color.opponent()).isMoveTime() ? 0 : tolerance - takenBack;
			after = remaining - charged - takenBack + control.gainAfter(clockMove);
		}
		clockMoves.put(color, clockMove + 1);
		remainingMs.put(color, after);
		remainingMs.merge(color.opponent(), given, Long::sum);
		receivedMs.put(color, 0L);
		receivedMs.put(color.opponent(), given);
		budgetMs.put(color, Math.min(capMs.get(color), budget - tolerance + gainMs.get(color)));
		Analysis analysis = lines.isEmpty() ? null : new Analysis(moves.size(), color, List.copyOf(lines.values()));
		lines.clear();
		lineAcceptedAt.clear();
		var played = new PlayedMove(uci, san, after, charged, credit, analysis, tolerance, given);
		moves.add(played);
		// The half-move clock restarts on a capture or pawn move only; a Chess960 castle (king onto its rook) is quiet.
		plies.add(new Adjudicator.Ply(color, moveNumber, Adjudicator.score(analysis), board.halfMoveClock() > 0));
		LOG.info("Game {} ply {}: {} {} in {} ms (lag credit {} ms, tolerance {} ms, {} ms to the opponent), {} ms left",
				setup.id(), moves.size(), color.name().toLowerCase(), uci, charged, credit, tolerance, given, after);
		var made = new GameEvent.MoveMade(setup.id(), moves.size(), color, played, board.fen(),
				remainingMs.get(Color.WHITE), remainingMs.get(Color.BLACK), budgetMs.get(Color.WHITE),
				budgetMs.get(Color.BLACK));
		Step end = gameEnd(color, made);
		if (end != null) {
			return end;
		}
		if (frozen) {
			return hold(List.of(made));
		}
		Step go = go(now);
		return new Step(go.messages(), concat(List.of(made), go.events()), go.goSent(), go.deadline(), null);
	}

	private Step gameEnd(Color mover, GameEvent made) {
		if (board.isMate()) {
			return finish(Result.winner(mover), Termination.NORMAL, "checkmate", List.of(made));
		}
		if (board.isStalemate()) {
			return finish(Result.DRAW, Termination.NORMAL, "stalemate", List.of(made));
		}
		if (board.isInsufficientMaterial()) {
			return finish(Result.DRAW, Termination.NORMAL, "insufficient material", List.of(made));
		}
		if (board.isThreefoldRepetition()) {
			return finish(Result.DRAW, Termination.NORMAL, "threefold repetition", List.of(made));
		}
		if (board.halfMoveClock() >= 100) {
			return finish(Result.DRAW, Termination.NORMAL, "fifty-move rule", List.of(made));
		}
		// The tables are exact where they hold the position, so they come before the engines' scores (F16).
		return tablebaseVerdict().or(() -> Adjudicator.verdict(setup.adjudication(), plies))
			.map(verdict -> finish(verdict.result(), Termination.ADJUDICATION, verdict.reason(), List.of(made)))
			.orElse(null);
	}

	/** The tablebase rule's verdict on the position now (F16), if it ends the game. */
	private Optional<Adjudicator.Verdict> tablebaseVerdict() {
		Adjudication.TablebaseRule rule = setup.adjudication().tablebase();
		if (rule == null || rule.maxPieces() == null) {
			return Optional.empty();
		}
		String fen = board.fen();
		if (!SyzygyTablebase.probeable(fen, Math.min(rule.maxPieces(), tablebase.pieces()))) {
			return Optional.empty();
		}
		return tablebase.probe(fen)
			.flatMap(wdl -> TablebaseAdjudicator.verdict(rule, wdl, board.halfMoveClock(), board.sideToMove(),
					SyzygyTablebase.material(fen)));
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
		if (!board.isLegal(ponder)) {
			return;
		}
		var after = board.copy();
		after.play(ponder);
		pondering.put(color, new Pondering(moves.size() + 2, ponder, board.san(ponder), after));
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
		var line = PvLines.line(ponder.position(), info);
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
		var line = PvLines.line(board, info);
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
		// A side whose client is away is not late: its clock decides (F12). Only present sides can be late.
		List<Color> late = Arrays.stream(Color.values())
			.filter(color -> !ready.contains(color) && !absent.contains(color))
			.toList();
		if (late.isEmpty()) {
			// every engine is ready or away; the game is held for its followers, which ends by itself
			return Step.NOTHING;
		}
		if (late.size() != 1) {
			return finish(null, Termination.ABANDONED, "neither engine got ready in time", List.of());
		}
		return lateForReady(late.getFirst());
	}

	private Step lateForReady(Color late) {
		return finish(Result.winner(late.opponent()), Termination.ABANDONED,
				late.name().toLowerCase() + "'s engine did not get ready in time", List.of());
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
		return board.hasMatingMaterial(color);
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
		Instant endedAt = Instant.now();
		var finished = new FinishedGame(setup, result, termination, reason, moves, startedAt, endedAt, true, null,
				pausesUntil(endedAt), false, playedFrom(endedAt));
		return new Step(messages, events, false, null, finished);
	}

	/**
	 * The server stops, and the game stops without a result where it is (F06). A replacement game continues from
	 * the position and clocks before the interrupted half-move.
	 */
	private Step interrupt(String reason) {
		// a held game that a restart restored stays held also when the server stops before it was assigned again
		if (phase == Phase.HELD || phase == Phase.CREATED && restored != null) {
			return stopHeld(reason);
		}
		phase = Phase.FINISHED;
		var interruption = new Interruption(board.fen(), remainingMs.get(Color.WHITE), remainingMs.get(Color.BLACK),
				null, clockMoves.get(Color.WHITE), clockMoves.get(Color.BLACK));
		LOG.info("Game {} interrupted after {} moves: {}", setup.id(), moves.size(), reason);
		List<Outgoing> messages = List.of(
				new Outgoing(Color.WHITE, new End(setup.id(), Color.WHITE, null, Termination.ABORTED, reason)),
				new Outgoing(Color.BLACK, new End(setup.id(), Color.BLACK, null, Termination.ABORTED, reason)));
		List<GameEvent> events = List.of(new GameEvent.GameInterrupted(setup.id(), interruption, reason),
				new GameEvent.GameEnded(setup.id(), null, Termination.ABORTED, reason, interruption.whiteMs(),
						interruption.blackMs()));
		Instant endedAt = Instant.now();
		var finished = new FinishedGame(setup, null, Termination.ABORTED, reason, moves, startedAt, endedAt, true,
				interruption, pausesUntil(endedAt), false, playedFrom(endedAt));
		return new Step(messages, events, false, null, finished);
	}

	// The admin's pause (F24)

	/** The tournament is paused after current moves, or no longer: a held game goes on once both engines are back. */
	private Step freeze(Holding holding, long now) {
		frozen = holding == Holding.FROZEN;
		withoutAway = holding == Holding.FREE_WITHOUT_AWAY;
		if (holding == Holding.NOT_CONTINUED && phase == Phase.HELD) {
			return finish(Result.DRAW, Termination.ADJUDICATION, GameRunner.NOT_CONTINUED, List.of());
		}
		if (!frozen && phase == Phase.HELD) {
			// A side whose client ended its seat while held gets a fresh engine now: the seat is assigned again.
			List<Outgoing> messages = new ArrayList<>();
			for (Color color : List.copyOf(released)) {
				if (!absent.contains(color)) {
					released.remove(color);
					rejoining.add(color);
					messages.add(new Outgoing(color, assign(color)));
				}
			}
			Step on = goOn(now, List.of());
			List<Outgoing> all = new ArrayList<>(messages);
			all.addAll(on.messages());
			return new Step(all, on.events(), on.goSent(), on.deadline(), null);
		}
		return Step.NOTHING;
	}

	/**
	 * Holds the game after the move under way, or before its first {@code go}: no clock runs, the seats keep their
	 * engines and stop pondering.
	 */
	private Step hold(List<GameEvent> before) {
		phase = Phase.HELD;
		heldSince = Instant.now();
		pondering.clear();
		ponderLines.clear();
		ponderAcceptedAt.clear();
		List<Outgoing> messages = new ArrayList<>();
		for (Color color : Color.values()) {
			if (!absent.contains(color)) {
				messages.add(new Outgoing(color, new Hold(setup.id(), color)));
			}
		}
		List<GameEvent> events = new ArrayList<>(before);
		events.add(new GameEvent.GameHeld(setup.id(), heldSince));
		LOG.info("Game {} is held by a pause after {} moves", setup.id(), moves.size());
		return new Step(messages, events, false, null, null);
	}

	/** The held game goes on if it may: not frozen, and both engines there and ready. */
	private Step goOn(long now, List<GameEvent> before) {
		// Both engines are there: no side away, being assigned again or released. A side that came back during play
		// is not in ready, which only counts the start and returns while held.
		// Without the away sides (F53) only a side whose client is there and whose engine is on its way is waited for.
		boolean waiting = !rejoining.isEmpty() || !withoutAway && !absent.isEmpty()
				|| released.stream().anyMatch(color -> !withoutAway || !absent.contains(color));
		if (phase != Phase.HELD || frozen || waiting) {
			return new Step(List.of(), before, false, null, null);
		}
		// an away side's client gets the seat again when it comes back, released or not
		released.clear();
		phase = Phase.AWAITING_MOVE;
		afterHold.addAll(EnumSet.allOf(Color.class));
		var pause = new GamePause(moves.size(), heldSince, Instant.now());
		pauses.add(pause);
		heldSince = null;
		LOG.info("Game {} goes on after its pause", setup.id());
		List<GameEvent> events = new ArrayList<>(before);
		events.add(new GameEvent.GameResumed(setup.id(), pause));
		Step go = go(now);
		return new Step(go.messages(), concat(events, go.events()), go.goSent(), go.deadline(), null);
	}

	/** The client ended a held seat, released by its owner or its engine gone: no failure, a fresh engine follows. */
	private Step release(Color color, End end) {
		ready.remove(color);
		boolean returning = rejoining.remove(color);
		LOG.info("Game {}: {}'s held seat was ended by its client ({}); it gets a fresh engine when the game goes on",
				setup.id(), color.name().toLowerCase(), printable(end.reason()));
		if (!frozen && !absent.contains(color)) {
			// already resumed, the game waits for the other side: the seat is assigned again at once
			rejoining.add(color);
			return new Step(List.of(new Outgoing(color, assign(color))), List.of(), false, null, null);
		}
		released.add(color);
		if (returning && absent.remove(color)) {
			// Its client is there, only the engine is not: the next change of the pause assigns the seat again. Not at
			// once, or an engine that never starts would be started over and over.
			return new Step(List.of(), List.of(new GameEvent.SeatBack(setup.id(), color)), false, null, null);
		}
		return Step.NOTHING;
	}

	/**
	 * The server stops while the game is held: it ends here without a word to the clients, which keep their engines,
	 * and continues as the same game after the start.
	 */
	private Step stopHeld(String reason) {
		phase = Phase.FINISHED;
		LOG.info("Game {} stays held across the stop: {}", setup.id(), reason);
		var finished = new FinishedGame(setup, null, Termination.ABORTED, reason, moves, startedAt, Instant.now(), true,
				null, List.copyOf(pauses), true, playStartedAt);
		return new Step(List.of(), List.of(), false, null, finished);
	}

	/**
	 * Where the duration of a game that ends at {@code endedAt} counts from: a game that ends before its first clock
	 * took no time, rather than the wait before it.
	 */
	private Instant playedFrom(Instant endedAt) {
		return playStartedAt == null ? endedAt : playStartedAt;
	}

	/** The pauses so far, the current one ending at {@code now}. */
	private List<GamePause> pausesUntil(Instant now) {
		List<GamePause> all = new ArrayList<>(pauses);
		if (heldSince != null) {
			all.add(new GamePause(moves.size(), heldSince, now));
		}
		return all;
	}

	/**
	 * Continues a game that a restart found held (F24): its moves are played again as they were written, with their
	 * clocks and budgets, and the game is held until both engines are back and the pause is lifted.
	 */
	private Step restore() {
		List<GameEvent> events = new ArrayList<>(List.of(new GameEvent.GameStarted(setup.id(),
				GameHeader.of(setup, startedAt).withPlayStartedAt(playStartedAt), budgetMs.get(Color.WHITE),
				setup.white().features(), setup.black().features())));
		for (PlayedMove move : restored.moves()) {
			Color mover = sideToMove();
			int moveNumber = board.moveNumber();
			if (!board.isLegal(move.uci())) {
				LOG.warn("Game {}: the written move {} is not legal in {}; it continues from here", setup.id(),
						move.uci(), board.fen());
				break;
			}
			board.play(move.uci());
			moves.add(move);
			if (move.book()) {
				plies.add(new Adjudicator.Ply(mover, moveNumber, null, board.halfMoveClock() > 0));
			}
			else {
				plies.add(new Adjudicator.Ply(mover, moveNumber, Adjudicator.score(move.analysis()),
						board.halfMoveClock() > 0));
				budgetMs.put(mover,
						Math.min(capMs.get(mover), budgetMs.get(mover) - move.toleranceMs() + gainMs.get(mover)));
				clockMoves.merge(mover, 1, Integer::sum);
				receivedMs.put(mover, 0L);
				receivedMs.put(mover.opponent(), move.creditMs());
				remainingMs.put(mover, move.clockAfterMs());
				remainingMs.merge(mover.opponent(), move.creditMs(), Long::sum);
			}
			events.add(new GameEvent.MoveMade(setup.id(), moves.size(), mover, move, board.fen(),
					remainingMs.get(Color.WHITE), remainingMs.get(Color.BLACK), budgetMs.get(Color.WHITE),
					budgetMs.get(Color.BLACK)));
		}
		remainingMs.put(Color.WHITE, restored.whiteMs());
		remainingMs.put(Color.BLACK, restored.blackMs());
		pauses.addAll(restored.pauses());
		List<Outgoing> messages = new ArrayList<>();
		for (Color color : Color.values()) {
			if (absent.contains(color)) {
				events.add(new GameEvent.SeatAway(setup.id(), color));
			}
			else {
				rejoining.add(color);
				messages.add(new Outgoing(color, assign(color)));
			}
		}
		phase = Phase.HELD;
		heldSince = restored.heldSince();
		events.add(new GameEvent.GameHeld(setup.id(), heldSince));
		LOG.info("Game {} continues held after the restart, after {} moves", setup.id(), moves.size());
		return new Step(messages, events, false, null, null);
	}

	private Step ignore(Color color, Object what, String why) {
		LOG.warn("Game {}: ignored {} from {}, it {}", setup.id(), what, color.name().toLowerCase(), why);
		return Step.NOTHING;
	}

	private Color sideToMove() {
		return board.sideToMove();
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
		CREATED, AWAITING_READY, AWAITING_MOVE,
		/** Held by an admin's pause (F24): no move is asked for and no clock runs. */
		HELD, FINISHED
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

		/** The client of an absent side is connected again, and its seat is held by the new connection. */
		record Returned(Color color) implements Input {
		}

		/** The server stops: the game is interrupted where it is, to be continued by a replacement game. */
		record Interrupted(String reason) implements Input {
		}

		/** The game need no longer wait for the spectators following into it. */
		record Released() implements Input {
		}

		/** The tournament is paused after current moves, or no longer (F24). */
		record Freeze(Holding holding) implements Input {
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
	 * @param position the position after the ponder move
	 */
	private record Pondering(int ply, String uci, String san, Position position) {
	}

	/** A message for the client of a seat. */
	record Outgoing(Color to, SeatMessage message) {
	}

	/** When the flag of the side to move falls, counted from the moment {@code go} was written. */
	record Deadline(int ply, long afterMs) {
	}

	/** A side's client is away: watch for it to sign in again (F12); only its flag ends the wait. */
	record Away(Color color) {
	}

	/**
	 * What to do after an input.
	 *
	 * @param messages to send, in this order
	 * @param events to publish
	 * @param goSent whether a {@code go} is among the messages, so that the time it was written is wanted
	 * @param deadline the new deadline of the side to move, or {@code null}
	 * @param finished the game, if it has ended
	 * @param away a side whose client went away, to watch for, or {@code null}
	 */
	record Step(List<Outgoing> messages, List<GameEvent> events, boolean goSent, Deadline deadline,
			FinishedGame finished, Away away) {

		static final Step NOTHING = new Step(List.of(), List.of(), false, null, null);

		Step(List<Outgoing> messages, List<GameEvent> events, boolean goSent, Deadline deadline,
				FinishedGame finished) {
			this(messages, events, goSent, deadline, finished, null);
		}
	}
}
