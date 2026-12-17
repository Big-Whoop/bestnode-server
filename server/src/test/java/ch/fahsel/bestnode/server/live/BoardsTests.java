package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.AnalysisLine;
import ch.fahsel.bestnode.server.game.Chess960;
import ch.fahsel.bestnode.server.game.Competitor;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameEvents;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.GamePause;
import ch.fahsel.bestnode.server.game.MachineLoad;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.tournament.Standings;
import ch.fahsel.bestnode.server.tournament.TournamentEvents;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class BoardsTests {

	private static final Duration INTERVAL = Duration.ofMillis(300);

	private final GameEvents events = new GameEvents();

	// no director: the games here are outside a tournament, or their standings are told by the test
	private final Boards boards = new Boards(events, new TournamentEvents(), null,
			new LiveProperties(Duration.ofSeconds(30), 16, Duration.ofMillis(100), INTERVAL));

	private Disposable following;

	@BeforeEach
	void follow() {
		following = boards.follow().subscribe();
	}

	@AfterEach
	void stop() {
		following.dispose();
	}

	@Test
	void sendsASnapshotThenEveryChangeAndTheRemovalAfterTheRetention() {
		UUID earlier = UUID.randomUUID();
		publish(new GameEvent.GameStarted(earlier, header(earlier, null), 0));
		UUID later = UUID.randomUUID();

		StepVerifier.create(boards.events(null, tournament -> Mono.just(true)))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.SNAPSHOT);
				assertThat(((Boards.Snapshot) event.data()).boards()).extracting(BoardView::id).containsExactly(earlier);
			})
			.then(() -> publish(new GameEvent.GameStarted(later, header(later, null), 0)))
			.assertNext(event -> {
				assertThat(board(event).id()).isEqualTo(later);
				assertThat(board(event).clocks().running()).as("waiting for the engines and followers").isNull();
			})
			.then(() -> publish(new GameEvent.PlayStarted(later, Instant.now())))
			.assertNext(event -> assertThat(board(event).clocks().running()).isEqualTo(Color.WHITE))
			.then(() -> publish(move(later, 1, Color.WHITE, "e2e4", "fen-1")))
			.assertNext(event -> {
				BoardView board = board(event);
				assertThat(board.fen()).isEqualTo("fen-1");
				assertThat(board.lastMove()).isEqualTo("e2e4");
				assertThat(board.moves()).isEqualTo(1);
				assertThat(board.clocks().running()).isEqualTo(Color.BLACK);
				assertThat(board.state()).isEqualTo(BoardView.BoardState.PLAYING);
			})
			.then(() -> publish(new GameEvent.SeatAway(later, Color.WHITE)))
			.assertNext(event -> assertThat(board(event).state()).isEqualTo(BoardView.BoardState.WAITING))
			.then(() -> publish(new GameEvent.GameEnded(later, Result.BLACK_WINS, Termination.TIME_FORFEIT,
					"White ran out of time", 0, 50_000)))
			.assertNext(event -> {
				BoardView board = board(event);
				assertThat(board.state()).isEqualTo(BoardView.BoardState.ENDED);
				assertThat(board.end().result()).isEqualTo(Result.BLACK_WINS);
				assertThat(board.clocks().running()).isNull();
			})
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(Boards.REMOVED);
				assertThat(((Boards.Removed) event.data()).id()).isEqualTo(later);
			})
			.thenCancel()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	void showsTheThreeBestLinesOfTheSideToMoveAndItsBestScoreFromWhitesView() {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));
		publish(new GameEvent.PlayStarted(id, Instant.now()));
		publish(move(id, 1, Color.WHITE, "e2e4", "fen-1"));
		publish(info(id, 1, Color.BLACK, 0, "e7e5", "c7c5", "e7e6", "d7d5"));

		BoardView board = boards.views(null).getFirst();
		assertThat(board.lines()).extracting(BoardView.BoardLine::rank).containsExactly(1, 2, 3);
		assertThat(board.lines()).extracting(BoardView.BoardLine::move).containsExactly("e7e5", "c7c5", "e7e6");
		assertThat(board.lines().getFirst().score().cp()).isEqualTo(-30);
		assertThat(board.eval().cp()).isEqualTo(30);

		// analysis of the side not to move, its ponder search, is not the board's
		publish(info(id, 1, Color.WHITE, 100, "d2d4"));
		assertThat(boards.views(null).getFirst().lines()).extracting(BoardView.BoardLine::move).startsWith("e7e5");
	}

	@Test
	void namesTheNumberPairOfADfrcStartPosition() {
		UUID dfrc = UUID.randomUUID();
		UUID chess960 = UUID.randomUUID();
		publish(new GameEvent.GameStarted(dfrc, chess960(dfrc, Chess960.dfrcStartFen(518, 312)), 0));
		publish(new GameEvent.GameStarted(chess960, chess960(chess960, Chess960.startFen(105)), 0));

		assertThat(boards.views(null)).extracting(BoardView::id, BoardView::dfrc)
			.containsExactlyInAnyOrder(tuple(dfrc, "518/312"),
					tuple(chess960, null));
	}

	@Test
	void sendsAnalysisAtMostOncePerIntervalAndTheNewest() {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));
		publish(new GameEvent.PlayStarted(id, Instant.now()));
		List<BoardView> received = new ArrayList<>();

		StepVerifier.create(boards.events(null, tournament -> Mono.just(true)))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.SNAPSHOT))
			.then(() -> IntStream.range(0, 20).forEach(i -> publish(info(id, 0, Color.WHITE, i, "e2e4"))))
			.thenConsumeWhile(event -> true, event -> received.add(board(event)))
			.expectTimeout(INTERVAL.multipliedBy(2).plusMillis(100))
			.verify(Duration.ofSeconds(5));

		assertThat(received).hasSizeBetween(1, 2);
		assertThat(received.getLast().lines().getFirst().score().cp()).isEqualTo(19);
	}

	@Test
	void keepsOnlyTheNewestViewOfAGameForASlowSpectator() {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));
		List<BoardView> received = new ArrayList<>();

		StepVerifier.create(boards.events(null, tournament -> Mono.just(true)), 1)
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.SNAPSHOT))
			.then(() -> IntStream.rangeClosed(1, 50)
				.forEach(ply -> publish(move(id, ply, ply % 2 == 1 ? Color.WHITE : Color.BLACK, "a2a3", "fen-" + ply))))
			.thenRequest(100)
			.thenConsumeWhile(event -> true, event -> received.add(board(event)))
			.expectTimeout(Duration.ofMillis(300))
			.verify(Duration.ofSeconds(5));

		// at most the views already in flight to the connection, then the newest; the ones between were replaced
		assertThat(received).hasSizeLessThanOrEqualTo(3);
		assertThat(received.getLast().moves()).isEqualTo(50);
	}

	@Test
	void showsOnlyTheGamesOfTheTournamentAndThoseTheSpectatorMaySee() {
		UUID cup = UUID.randomUUID();
		UUID hidden = UUID.randomUUID();
		UUID inCup = UUID.randomUUID();
		UUID inHidden = UUID.randomUUID();
		UUID outside = UUID.randomUUID();
		publish(new GameEvent.GameStarted(inCup, header(inCup, cup), 0));
		publish(new GameEvent.GameStarted(inHidden, header(inHidden, hidden), 0));
		publish(new GameEvent.GameStarted(outside, header(outside, null), 0));

		StepVerifier.create(boards.events(null, tournament -> Mono.just(cup.equals(tournament))))
			.assertNext(event -> assertThat(((Boards.Snapshot) event.data()).boards()).extracting(BoardView::id)
				.containsExactly(inCup))
			.then(() -> publish(move(inHidden, 1, Color.WHITE, "e2e4", "fen")))
			.then(() -> publish(move(inCup, 1, Color.WHITE, "d2d4", "fen")))
			.assertNext(event -> assertThat(board(event).id()).isEqualTo(inCup))
			.thenCancel()
			.verify(Duration.ofSeconds(5));

		StepVerifier.create(boards.events(cup, tournament -> Mono.just(true)))
			.assertNext(event -> assertThat(((Boards.Snapshot) event.data()).boards()).extracting(BoardView::id)
				.containsExactly(inCup))
			.thenCancel()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	void showsEachSidesEloEstimateAndMachineLoad() {
		UUID cup = UUID.randomUUID();
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, cup), 0));
		publish(new GameEvent.LoadChanged(id, new MachineLoad(3, 1), new MachineLoad(3, 2)));
		boards.standings(cup, new Standings(List.of(standing("w/one", 42.0, 30.0), standing("b/two", -42.0, 30.0)),
				List.of(), null));

		BoardView board = boards.views(cup).getFirst();
		assertThat(board.white().elo()).isEqualTo(42.0);
		assertThat(board.black().eloError()).isEqualTo(30.0);
		assertThat(board.white().load()).isEqualTo(3);
		assertThat(board.black().load()).isEqualTo(1);
		assertThat(board.tournament()).isEqualTo("Cup");
		assertThat(board.round()).isEqualTo("1.2");
	}

	@Test
	void sendsTheSnapshotFirstAndTheChangesWhileItIsTakenAfterIt() {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));

		// a slow visibility check: the move is made while the snapshot is being taken
		StepVerifier.create(boards.events(null, tournament -> Mono.delay(Duration.ofMillis(200)).thenReturn(true)))
			.then(() -> publish(move(id, 1, Color.WHITE, "e2e4", "fen-1")))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.SNAPSHOT))
			.assertNext(event -> assertThat(board(event).fen()).isEqualTo("fen-1"))
			.thenCancel()
			.verify(Duration.ofSeconds(5));
	}

	@Test
	void countsTheRunningClockDownInALaterViewAndStopsItWhileHeld() throws InterruptedException {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));
		publish(new GameEvent.PlayStarted(id, Instant.now()));
		publish(move(id, 1, Color.WHITE, "e2e4", "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"));
		Thread.sleep(120);

		BoardView later = boards.views(null).getFirst();
		assertThat(later.clocks().blackMs()).isLessThanOrEqualTo(60_000 - 100);
		assertThat(later.clocks().whiteMs()).isEqualTo(59_000);

		publish(new GameEvent.GameHeld(id, Instant.now()));
		BoardView held = boards.views(null).getFirst();
		assertThat(held.state()).isEqualTo(BoardView.BoardState.PAUSED);
		assertThat(held.clocks().running()).isNull();
		Thread.sleep(50);
		assertThat(boards.views(null).getFirst().clocks().blackMs()).isEqualTo(held.clocks().blackMs());

		publish(new GameEvent.GameResumed(id, new GamePause(1, Instant.now(), Instant.now())));
		BoardView resumed = boards.views(null).getFirst();
		assertThat(resumed.state()).isEqualTo(BoardView.BoardState.PLAYING);
		assertThat(resumed.clocks().running()).isEqualTo(Color.BLACK);
	}

	@Test
	void runsNoClockBeforeTheFirstOneStartsNotEvenAfterBookMoves() throws InterruptedException {
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, null), 0));
		publish(new GameEvent.MoveMade(id, 1, Color.WHITE, new PlayedMove("e2e4", "e4", 60_000, 0, 0, null, 0, 0, true),
				"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1", 60_000, 60_000));
		Thread.sleep(120);

		BoardView waiting = boards.views(null).getFirst();
		assertThat(waiting.clocks().running()).isNull();
		assertThat(waiting.clocks().whiteMs()).isEqualTo(60_000);
		assertThat(waiting.clocks().blackMs()).isEqualTo(60_000);

		publish(new GameEvent.PlayStarted(id, Instant.now()));
		assertThat(boards.views(null).getFirst().clocks().running()).isEqualTo(Color.BLACK);
	}

	@Test
	void keepsNoStandingsOfATournamentWithoutARunningGame() {
		UUID cup = UUID.randomUUID();
		boards.standings(cup, new Standings(List.of(standing("w/one", 42.0, 30.0)), List.of(), null));
		UUID id = UUID.randomUUID();
		publish(new GameEvent.GameStarted(id, header(id, cup), 0));

		assertThat(boards.views(cup).getFirst().white().elo()).isNull();
	}

	private void publish(GameEvent event) {
		GameFixtures.publish(events, event);
	}

	private static BoardView board(LiveEvent event) {
		assertThat(event.type()).isEqualTo(Boards.BOARD);
		return (BoardView) event.data();
	}

	private static GameHeader header(UUID id, UUID tournament) {
		return new GameHeader(id, tournament, tournament == null ? null : "Cup", "1.2",
				new Competitor("w", "one", "one 1.0"), new Competitor("b", "two", "two 1.0"), Notation.START_FEN,
				new TimeControl(60_000, 1_000), Instant.now(), null, null, null, Variant.STANDARD, null, null);
	}

	private static GameHeader chess960(UUID id, String startFen) {
		return new GameHeader(id, null, null, "1.1", new Competitor("w", "one", "one 1.0"),
				new Competitor("b", "two", "two 1.0"), startFen, new TimeControl(60_000, 1_000), Instant.now(), null, null,
				null, Variant.CHESS960, null, null);
	}

	private static GameEvent.MoveMade move(UUID id, int ply, Color color, String uci, String fen) {
		return new GameEvent.MoveMade(id, ply, color, new PlayedMove(uci, uci, 59_000, 1_000, 0, null), fen, 59_000,
				60_000);
	}

	/** Lines of the side to move, the first scored {@code cp} for it, each later one 10 cp worse. */
	private static GameEvent.InfoReceived info(UUID id, int ply, Color color, int cp, String... moves) {
		List<AnalysisLine> lines = IntStream.range(0, moves.length)
			.mapToObj(i -> new AnalysisLine(i + 1, 20, null, new Score(color == Color.BLACK ? -30 - 10 * i + cp : cp - 10 * i,
					null, null), null, null, null, List.of(moves[i]), List.of(moves[i])))
			.toList();
		return new GameEvent.InfoReceived(id, null, new Analysis(ply, color, lines));
	}

	private static Standings.Standing standing(String entrant, double elo, double error) {
		return new Standings.Standing(1, false, entrant, 1, 0, null, 1, 1, false, elo, error, null, 100, null);
	}
}
