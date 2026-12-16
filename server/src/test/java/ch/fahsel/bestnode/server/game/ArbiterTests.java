package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ArbiterTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000002");

	/** The lag compensation of ADR 0014 alone; {@link ToleranceBudgetTests} has the budget of F12. */
	private static final ArbiterProperties.Tolerance NO_TOLERANCE = new ArbiterProperties.Tolerance(0, 40, 0, 0);

	private final AtomicLong roundTrip = new AtomicLong();

	private long now;

	private Arbiter arbiter;

	@Test
	void assignsBothSeatsAndStartsTheClockWhenBothAreReady() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 1_000);

		Step start = arbiter.on(new Input.Start(), now);

		assertThat(start.messages()).extracting(Arbiter.Outgoing::to).containsExactly(Color.WHITE, Color.BLACK);
		assertThat((Assign) start.messages().get(0).message()).satisfies(assign -> {
			assertThat(assign.engine()).isEqualTo("white-engine");
			assertThat(assign.opponent()).isEqualTo("black-engine 1.0 (black-client)");
			assertThat(assign.timeControl()).isEqualTo(new TimeControl(60_000, 1_000));
		});
		assertThat(seat(Color.WHITE, new Ready(GAME, Color.WHITE)).messages()).isEmpty();
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(go.goSent()).isTrue();
		assertThat(go.messages()).singleElement().satisfies(outgoing -> {
			assertThat(outgoing.to()).isEqualTo(Color.WHITE);
			assertThat(outgoing.message()).isEqualTo(new Go(GAME, Color.WHITE, List.of(), 60_000, 60_000, 1_000, 1_000));
		});
	}

	@Test
	void aHeldGameStartsOnlyWhenItIsReleasedAndItsEnginesAreReady() {
		var setup = new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0));
		arbiter = new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE),
				color -> roundTrip.get(), Instant.now(), true);
		arbiter.on(new Input.Start(), now);
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));

		assertThat(seat(Color.BLACK, new Ready(GAME, Color.BLACK))).isEqualTo(Step.NOTHING);
		// ready in time, only held: the ready timeout does not end the game
		assertThat(arbiter.on(new Input.ReadyTimedOut(), now)).isEqualTo(Step.NOTHING);
		Step go = arbiter.on(new Input.Released(), now);
		assertThat(go.goSent()).isTrue();
		assertThat(go.messages()).singleElement().satisfies(outgoing -> assertThat(outgoing.to()).isEqualTo(Color.WHITE));
		assertThat(arbiter.on(new Input.Released(), now)).isEqualTo(Step.NOTHING);
	}

	@Test
	void theDurationCountsFromTheFirstClockNotFromTheAssignment() {
		var setup = new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0));
		Instant assigned = Instant.now().minusSeconds(30);
		arbiter = new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE),
				color -> roundTrip.get(), assigned, true);

		Step start = arbiter.on(new Input.Start(), now);
		assertThat(start.events()).noneMatch(GameEvent.PlayStarted.class::isInstance)
			.first()
			.satisfies(started -> assertThat(((GameEvent.GameStarted) started).header().playStartedAt()).isNull());
		// the engines are ready, the followers are not there yet: no clock runs
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		assertThat(seat(Color.BLACK, new Ready(GAME, Color.BLACK)).events()).isEmpty();
		Step go = arbiter.on(new Input.Released(), now);

		assertThat(go.events()).singleElement().isInstanceOfSatisfying(GameEvent.PlayStarted.class,
				started -> assertThat(started.at()).isAfter(assigned));
		Instant playStartedAt = ((GameEvent.PlayStarted) go.events().getFirst()).at();
		assertThat(move(Color.WHITE, "e2e4").events()).noneMatch(GameEvent.PlayStarted.class::isInstance);
		Step end = arbiter.on(new Input.Aborted(Color.BLACK, "gone"), now);
		assertThat(end.finished().startedAt()).isEqualTo(assigned);
		assertThat(end.finished().playStartedAt()).isEqualTo(playStartedAt);
	}

	@Test
	void aGameThatEndsBeforeItsFirstClockTookNoTime() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Start(), now);

		FinishedGame finished = arbiter.on(new Input.ReadyTimedOut(), now).finished();

		assertThat(finished.playStartedAt()).isEqualTo(finished.endedAt());
	}

	@Test
	void aGameReleasedBeforeItsEnginesAreReadyStartsWhenTheyAre() {
		var setup = new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0));
		arbiter = new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE),
				color -> roundTrip.get(), Instant.now(), true);

		assertThat(arbiter.on(new Input.Released(), now)).isEqualTo(Step.NOTHING);
		arbiter.on(new Input.Start(), now);
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		assertThat(seat(Color.BLACK, new Ready(GAME, Color.BLACK)).goSent()).isTrue();
	}

	@Test
	void ignoresAReadyThatIsNotAwaited() {
		arbiter = started(Notation.START_FEN, 60_000, 0);

		assertThat(seat(Color.WHITE, new Ready(GAME, Color.WHITE))).isEqualTo(Step.NOTHING);
	}

	@Test
	void ignoresABestMoveOutOfTurn() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();

		assertThat(seat(Color.BLACK, new BestMove(GAME, Color.BLACK, "e7e5", 0))).isEqualTo(Step.NOTHING);
		assertThat(move(Color.WHITE, "e2e4").messages().getFirst().message()).isInstanceOf(Go.class);
	}

	@ParameterizedTest(name = "elapsed {0} ms, engine says {1} ms, round trip {2} ms: charged {3} ms")
	@CsvSource({ "1500, 1400, 200, 1400", // honest: credit is what the engine did not use
			"1500, 0, 200, 1300", // the client claims no engine time: at most the round trip
			"1500, 5000, 200, 1500", // the client claims more than elapsed: no credit
			"3000, 0, 5000, 2000", // at most max-lag-compensation
			"1500, 1400, 0, 1500", // no round trip measured yet: no credit
			"50, -1000, 800, 0" // a negative engine time counts as 0: the credit never exceeds the elapsed time
	})
	void chargesTheMeasuredTimeLessTheLagCredit(long elapsed, long engineTime, long rtt, long charged) {
		arbiter = started(Notation.START_FEN, 60_000, 1_000);
		roundTrip.set(rtt);
		goSent();
		now += elapsed;

		Step step = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", engineTime));

		long white = 60_000 - charged + 1_000;
		assertThat(step.messages().getFirst().message())
			.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4"), white, 60_000, 1_000, 1_000));
		assertThat(step.events()).singleElement()
			.isEqualTo(new GameEvent.MoveMade(GAME, 1, Color.WHITE,
					new PlayedMove("e2e4", "e4", white, charged, elapsed - charged, null),
					"rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", white, 60_000));
	}

	@Test
	void setsTheDeadlineToTheRemainingTimePlusTheCappedRoundTrip() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		roundTrip.set(300);

		assertThat(goSent().deadline()).isEqualTo(new Arbiter.Deadline(0, 60_300));
		roundTrip.set(5_000);
		move(Color.WHITE, "e2e4");
		assertThat(goSent().deadline().afterMs()).isEqualTo(61_000);
	}

	@Test
	void aSideWhoseDeadlinePassesLosesOnTime() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();

		Step step = arbiter.on(new Input.DeadlineReached(0), now);

		assertThat(step.messages()).extracting(Arbiter.Outgoing::message)
			.containsExactly(new Stop(GAME, Color.WHITE),
					new End(GAME, Color.WHITE, Result.BLACK_WINS, Termination.TIME_FORFEIT, "white's flag fell"),
					new End(GAME, Color.BLACK, Result.BLACK_WINS, Termination.TIME_FORFEIT, "white's flag fell"));
		assertThat(step.finished().result()).isEqualTo(Result.BLACK_WINS);
	}

	@Test
	void ignoresADeadlineOfAnEarlierMove() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		move(Color.WHITE, "e2e4");
		goSent();

		assertThat(arbiter.on(new Input.DeadlineReached(0), now)).isEqualTo(Step.NOTHING);
	}

	@Test
	void aMoveThatTookLongerThanTheRemainingTimeLosesOnTime() {
		arbiter = started(Notation.START_FEN, 1_000, 0);
		goSent();
		now += 1_001;

		Step step = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_001));

		assertThat(step.messages()).extracting(Arbiter.Outgoing::message).noneMatch(Stop.class::isInstance);
		assertThat(step.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
		assertThat(step.finished().result()).isEqualTo(Result.BLACK_WINS);
	}

	@ParameterizedTest(name = "{0}: {1}")
	@CsvSource({ "8/8/8/4k3/8/8/4P3/4K3 w - - 0 1, 1/2-1/2", // black has a lone king
			"8/8/8/4k3/8/8/4P3/4K3 b - - 0 1, 1-0", // white has a pawn
			"8/8/8/3nk3/8/8/4P3/4K3 w - - 0 1, 1/2-1/2", // king and knight
			"8/8/8/3bk3/8/8/4P3/4K3 w - - 0 1, 1/2-1/2", // king and bishop
			"8/8/8/2nnk3/8/8/4P3/4K3 w - - 0 1, 0-1" // two knights can mate with help
	})
	void aFallingFlagAgainstAnOpponentWhoCannotMateIsADraw(String fen, String result) {
		arbiter = started(fen, 60_000, 0);
		goSent();

		Step step = arbiter.on(new Input.DeadlineReached(0), now);

		assertThat(step.finished().result().pgn()).isEqualTo(result);
		assertThat(step.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@ParameterizedTest
	@CsvSource({ "e2-e4", "Nf3", "e2e4 quit", "''" })
	void aMoveThatIsNotUciNotationLosesByRulesInfraction(String move) {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();

		Step step = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, move, 0));

		assertThat(step.finished().result()).isEqualTo(Result.BLACK_WINS);
		assertThat(step.finished().termination()).isEqualTo(Termination.RULES_INFRACTION);
	}

	@Test
	void anIllegalMoveLosesByRulesInfraction() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		move(Color.WHITE, "e2e4");

		Step step = move(Color.BLACK, "e7e4");

		assertThat(step.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(step.finished().termination()).isEqualTo(Termination.RULES_INFRACTION);
		assertThat(step.finished().reason()).isEqualTo("black played the illegal move e7e4");
	}

	@Test
	void checkmateWinsForTheSideThatMated() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		move(Color.WHITE, "f2f3");
		move(Color.BLACK, "e7e5");
		move(Color.WHITE, "g2g4");

		Step step = move(Color.BLACK, "d8h4");

		assertThat(step.finished().result()).isEqualTo(Result.BLACK_WINS);
		assertThat(step.finished().termination()).isEqualTo(Termination.NORMAL);
		assertThat(step.finished().reason()).isEqualTo("checkmate");
		assertThat(step.finished().moves()).extracting(PlayedMove::uci).containsExactly("f2f3", "e7e5", "g2g4", "d8h4");
		assertThat(step.events()).hasSize(2).last().isInstanceOf(GameEvent.GameEnded.class);
	}

	@ParameterizedTest(name = "{2}")
	@CsvSource({ "k7/8/1Q6/8/8/8/8/7K w - - 0 1, b6c7, stalemate",
			"k7/8/8/8/8/8/1p6/K7 w - - 0 1, a1b2, insufficient material",
			"k7/8/8/8/8/8/8/KR6 w - - 99 80, b1b2, fifty-move rule" })
	void drawnPositionsEndTheGame(String fen, String move, String reason) {
		arbiter = started(fen, 60_000, 0);

		Step step = move(Color.WHITE, move);

		assertThat(step.finished().result()).isEqualTo(Result.DRAW);
		assertThat(step.finished().termination()).isEqualTo(Termination.NORMAL);
		assertThat(step.finished().reason()).isEqualTo(reason);
	}

	@Test
	void threefoldRepetitionIsADraw() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		List<String> shuffle = List.of("g1f3", "g8f6", "f3g1", "f6g8");
		for (int i = 0; i < 7; i++) {
			assertThat(move(i % 2 == 0 ? Color.WHITE : Color.BLACK, shuffle.get(i % 4)).finished()).isNull();
		}

		Step step = move(Color.BLACK, "f6g8");

		assertThat(step.finished().result()).isEqualTo(Result.DRAW);
		assertThat(step.finished().reason()).isEqualTo("threefold repetition");
	}

	@Test
	void anEngineThatFailsLosesByAbandonment() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		Step failed = seat(Color.WHITE, new End(GAME, Color.WHITE, null, null, "engine exited"));
		assertThat(failed.finished().result()).isEqualTo(Result.BLACK_WINS);
		assertThat(failed.finished().termination()).isEqualTo(Termination.ABANDONED);
	}

	@Test
	void aLostConnectionStopsNothingAndOnlyTheFlagDecides() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();
		now += 10_000;

		Step lost = arbiter.on(new Input.Disconnected(Color.WHITE), now);

		assertThat(lost.finished()).isNull();
		assertThat(lost.messages()).isEmpty();
		assertThat(lost.away()).isEqualTo(new Arbiter.Away(Color.WHITE));
		assertThat(lost.events()).containsExactly(new GameEvent.SeatAway(GAME, Color.WHITE));
		now += 50_000;
		Step flag = arbiter.on(new Input.DeadlineReached(0), now);
		assertThat(flag.finished().result()).isEqualTo(Result.BLACK_WINS);
		assertThat(flag.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@Test
	void aSideBackInTimeMovesWithTheClockThatRanSinceItsGo() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();
		now += 1_000;
		arbiter.on(new Input.Disconnected(Color.WHITE), now);
		now += 1_500;

		Step returned = arbiter.on(new Input.Returned(Color.WHITE), now);
		assertThat(returned.messages()).singleElement().satisfies(outgoing -> {
			assertThat(outgoing.to()).isEqualTo(Color.WHITE);
			assertThat(outgoing.message()).isInstanceOf(Assign.class);
		});
		now += 500;
		Step ready = seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		assertThat(ready.goSent()).isFalse();
		assertThat(ready.events()).containsExactly(new GameEvent.SeatBack(GAME, Color.WHITE));
		assertThat(ready.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message())
				.isEqualTo(new Go(GAME, Color.WHITE, List.of(), 57_000, 60_000, 0, 0)));
		now += 1_000;
		Step moved = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_000));

		assertThat(moved.events()).first().isInstanceOfSatisfying(GameEvent.MoveMade.class,
				made -> assertThat(made.whiteMs()).isEqualTo(56_000));
	}

	@Test
	void aSideAwayDuringTheOpponentsTurnGetsTheMoveWhenItIsBack() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		goSent();
		arbiter.on(new Input.Disconnected(Color.BLACK), now);
		now += 10;

		Step moved = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 10));
		assertThat(moved.messages()).isEmpty();
		assertThat(moved.goSent()).isFalse();
		assertThat(moved.deadline()).isEqualTo(new Arbiter.Deadline(1, 60_000));
		now += 2_000;
		arbiter.on(new Input.Returned(Color.BLACK), now);
		Step ready = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(ready.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message())
				.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4"), 59_990, 58_000, 0, 0)));
	}

	@Test
	void theServerInterruptsAGameWhereItIs() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		move(Color.WHITE, "e2e4");

		Step interrupted = arbiter.on(new Input.Interrupted("the server restarted"), now);

		assertThat(interrupted.finished().interruption().byServer()).isTrue();
		assertThat(interrupted.finished().interruption().whiteMs()).isEqualTo(59_990);
		assertThat(interrupted.finished().reason()).isEqualTo("the server restarted");
	}

	@Test
	void aReplacementGameStartsWithItsOwnClocks() {
		arbiter = arbiter(new GameSetup(GAME, UUID.randomUUID(), "cup", "1.1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1",
				new TimeControl(60_000, 0), 1, false, 59_990L, 60_000L, UUID.randomUUID()));

		Step start = arbiter.on(new Input.Start(), now);
		assertThat((Assign) start.messages().getFirst().message()).satisfies(assign -> {
			assertThat(assign.whiteMs()).isEqualTo(59_990);
			assertThat(assign.blackMs()).isEqualTo(60_000);
		});
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(go.messages().getFirst().message()).isEqualTo(new Go(GAME, Color.BLACK, List.of(), 59_990, 60_000, 0, 0));
	}

	@Test
	void aGameStartsWithoutASideThatIsAwayAndAssignsItWhenItIsBack() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);

		Step away = arbiter.on(new Input.Disconnected(Color.BLACK), now);
		assertThat(away.finished()).isNull();
		assertThat(away.away()).isEqualTo(new Arbiter.Away(Color.BLACK));
		Step start = arbiter.on(new Input.Start(), now);

		assertThat(start.messages()).extracting(Arbiter.Outgoing::to).containsExactly(Color.WHITE);
		assertThat(start.events()).last().isEqualTo(new GameEvent.SeatAway(GAME, Color.BLACK));
		Step go = seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		assertThat(go.goSent()).isTrue();
		Step moved = move(Color.WHITE, "e2e4");
		assertThat(moved.messages()).as("black is away").isEmpty();
		assertThat(moved.deadline()).isEqualTo(new Arbiter.Deadline(1, 60_000));
		now += 3_000;

		assertThat(arbiter.on(new Input.Returned(Color.BLACK), now).messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Assign.class));
		Step back = seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(back.events()).containsExactly(new GameEvent.SeatBack(GAME, Color.BLACK));
		assertThat(back.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message())
				.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4"), 59_990, 57_000, 0, 0)));
	}

	@Test
	void aSideThatGoesAwayBeforeItIsReadyDoesNotHoldUpTheStart() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Start(), now);
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));

		Step away = arbiter.on(new Input.Disconnected(Color.BLACK), now);

		assertThat(away.goSent()).isTrue();
		assertThat(away.messages()).singleElement().satisfies(outgoing -> assertThat(outgoing.to()).isEqualTo(Color.WHITE));
	}

	@Test
	void aGameWhoseSidesAreBothAwayRunsWhitesClockAndWhiteLosesOnTime() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Disconnected(Color.WHITE), now);
		arbiter.on(new Input.Disconnected(Color.BLACK), now);

		Step start = arbiter.on(new Input.Start(), now);

		assertThat(start.messages()).as("nobody to assign").isEmpty();
		assertThat(start.deadline()).isEqualTo(new Arbiter.Deadline(0, 60_000));
		assertThat(arbiter.on(new Input.ReadyTimedOut(), now).finished()).as("nobody is late for ready").isNull();
		FinishedGame finished = arbiter.on(new Input.DeadlineReached(0), now + 61_000).finished();
		assertThat(finished.result()).isEqualTo(Result.BLACK_WINS);
		assertThat(finished.termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@Test
	void aGameWhoseSidesAreBothAwayWaitsForItsFollowersThenRunsWhitesClock() {
		arbiter = new Arbiter(new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0)),
				new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE), color -> roundTrip.get(),
				Instant.now(), true);
		arbiter.on(new Input.Disconnected(Color.WHITE), now);
		arbiter.on(new Input.Disconnected(Color.BLACK), now);

		assertThat(arbiter.on(new Input.Start(), now).deadline()).as("held for the followers").isNull();
		assertThat(arbiter.on(new Input.ReadyTimedOut(), now).finished()).as("nobody is late for ready").isNull();
		assertThat(arbiter.on(new Input.Released(), now + 5_000).deadline()).isEqualTo(new Arbiter.Deadline(0, 60_000));
	}

	@Test
	void aPresentSideThatIsNotReadyInTimeLosesWhenItsOpponentIsAway() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Disconnected(Color.BLACK), now);
		arbiter.on(new Input.Start(), now);

		FinishedGame finished = arbiter.on(new Input.ReadyTimedOut(), now).finished();

		assertThat(finished.result()).isEqualTo(Result.BLACK_WINS);
		assertThat(finished.reason()).isEqualTo("white's engine did not get ready in time");
	}

	@Test
	void anEndFromAClientIsMadePrintable() {
		arbiter = started(Notation.START_FEN, 60_000, 0);

		Step step = seat(Color.WHITE, new End(GAME, Color.WHITE, null, null, "crash\n[Result \"1-0\"]" + "x".repeat(300)));

		assertThat(step.finished().reason()).doesNotContain("\n").hasSizeLessThan(260);
	}

	@Test
	void aSideThatIsNotReadyInTimeLosesAndNeitherMeansTheGameDoesNotCount() {
		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Start(), now);
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(arbiter.on(new Input.ReadyTimedOut(), now).finished().result()).isEqualTo(Result.BLACK_WINS);

		arbiter = arbiter(Notation.START_FEN, 60_000, 0);
		arbiter.on(new Input.Start(), now);
		FinishedGame none = arbiter.on(new Input.ReadyTimedOut(), now).finished();
		assertThat(none.counted()).isFalse();

		arbiter = started(Notation.START_FEN, 60_000, 0);
		assertThat(arbiter.on(new Input.ReadyTimedOut(), now)).isEqualTo(Step.NOTHING);
	}

	@Test
	void keepsTheLatestValidInfoAndIgnoresInvalidOnes() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		var info = new Info(GAME, Color.WHITE, 0, 1, 12, 18, null, 1_000L, 10_000L, 100L, List.of("e2e4", "e7e5"));

		var line = new AnalysisLine(1, 12, 18, null, 1_000L, 10_000L, 100L, List.of("e2e4", "e7e5"), List.of("e4", "e5"));
		assertThat(seat(Color.WHITE, info).events())
			.containsExactly(new GameEvent.InfoReceived(GAME, info, new Analysis(0, Color.WHITE, List.of(line))));
		assertThat(arbiter.latestInfo(Color.WHITE)).isEqualTo(info);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, 12, 18, null, 1_000L, 10_000L, 100L,
				List.of("e2e4", "quit")))).isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, -1, null, null, null, null, null, null)))
			.isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, 12, null, null, null, null, null,
				Collections.nCopies(Arbiter.MAX_PV + 1, "e2e4")))).isEqualTo(Step.NOTHING);
		assertThat(arbiter.latestInfo(Color.WHITE)).isEqualTo(info);
	}

	@Test
	void keepsOnlyTheSideToMovesAnalysisOfTheCurrentPositionAndGivesItToItsMove() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		var current = new Info(GAME, Color.WHITE, 0, 1, 10, null, null, null, null, null, List.of("e2e4", "e7e5"));

		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 1, 1, 10, null, null, null, null, null,
				List.of("e2e4")))).as("another position").isEqualTo(Step.NOTHING);
		assertThat(seat(Color.BLACK, new Info(GAME, Color.BLACK, 0, 1, 10, null, null, null, null, null,
				List.of("e7e5")))).as("the side not to move").isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 2, 10, null, null, null, null, null,
				List.of("d2d4")))).as("beyond MultiPV").isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, null, 1, 10, null, null, null, null, null,
				List.of("d2d4")))).as("no position").isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, 10, null, null, null, null, null,
				List.of("e7e5")))).as("no legal move").isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, current).events()).hasSize(1);

		Step played = move(Color.WHITE, "e2e4");

		var made = (GameEvent.MoveMade) played.events().getFirst();
		assertThat(made.move().analysis()).isEqualTo(new Analysis(0, Color.WHITE, List.of(new AnalysisLine(1, 10, null,
				null, null, null, null, List.of("e2e4", "e7e5"), List.of("e4", "e5")))));
		assertThat(move(Color.BLACK, "e7e5").events().getFirst())
			.extracting(event -> ((GameEvent.MoveMade) event).move().analysis())
			.as("the analysis of the last position is not carried over")
			.isNull();
	}

	@Test
	void acceptsALineAtMostEveryMinimumInterval() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		var info = new Info(GAME, Color.WHITE, 0, 1, 10, null, null, null, null, null, List.of("e2e4"));

		assertThat(seat(Color.WHITE, info).events()).hasSize(1);
		now += Arbiter.MIN_INFO_INTERVAL_MS - 1;
		assertThat(seat(Color.WHITE, info)).isEqualTo(Step.NOTHING);
		now += 1;
		assertThat(seat(Color.WHITE, info).events()).hasSize(1);
	}

	@Test
	void givesAMoveTheNewestLineEvenWhenItCameTooSoonToBeShown() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, 10, null, null, null, null, null, List.of("d2d4")));
		now += 1;
		assertThat(seat(Color.WHITE, new Info(GAME, Color.WHITE, 0, 1, 20, null, null, null, null, null,
				List.of("e2e4", "e7e5")))).isEqualTo(Step.NOTHING);

		var made = (GameEvent.MoveMade) move(Color.WHITE, "e2e4").events().getFirst();

		assertThat(made.move().analysis().best().depth()).isEqualTo(20);
		assertThat(made.move().analysis().best().san()).containsExactly("e4", "e5");
	}

	@Test
	void reportsTheRemainingClocksAtTheEndAndZeroForAFallenFlag() {
		arbiter = started(Notation.START_FEN, 1_000, 0);
		goSent();

		Step step = arbiter.on(new Input.DeadlineReached(0), now);

		assertThat(step.events()).last()
			.isEqualTo(new GameEvent.GameEnded(GAME, Result.BLACK_WINS, Termination.TIME_FORFEIT, "white's flag fell", 0,
					1_000));
	}

	@Test
	void ignoresEverythingAfterTheEnd() {
		arbiter = started(Notation.START_FEN, 60_000, 0);
		seat(Color.WHITE, new End(GAME, Color.WHITE, null, null, "engine exited"));

		assertThat(arbiter.on(new Input.Disconnected(Color.BLACK), now)).isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 0))).isEqualTo(Step.NOTHING);
	}

	@Test
	void assignsTheTournamentsMultiPvAndPonderSetting() {
		arbiter = arbiter(tournamentSetup(3, true));

		Step start = arbiter.on(new Input.Start(), now);

		assertThat((Assign) start.messages().get(1).message()).satisfies(assign -> {
			assertThat(assign.multiPv()).isEqualTo(3);
			assertThat(assign.ponder()).isTrue();
			assertThat(assign.tournament()).isEqualTo("Cup");
			assertThat(assign.round()).isEqualTo("2.1.1");
		});
	}

	@Test
	void keepsUpToTheGamesMultiPvLines() {
		arbiter = arbiter(tournamentSetup(2, false));
		start();
		goSent();

		seat(Color.WHITE, info(Color.WHITE, 0, 1, List.of("e2e4"), null));
		now += 100;
		seat(Color.WHITE, info(Color.WHITE, 0, 2, List.of("d2d4"), null));
		now += 100;
		Step third = seat(Color.WHITE, info(Color.WHITE, 0, 3, List.of("c2c4"), null));

		assertThat(third).isEqualTo(Step.NOTHING);
		now += 10;
		Step played = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 10));
		GameEvent.MoveMade made = (GameEvent.MoveMade) played.events().getFirst();
		assertThat(made.move().analysis().lines()).extracting(AnalysisLine::rank).containsExactly(1, 2);
	}

	@Test
	void acceptsPonderOutputOnlyForThePonderMoveOfTheSideThatJustMoved() {
		arbiter = arbiter(tournamentSetup(1, true));
		start();
		goSent();
		now += 10;
		seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 10, "e7e5"));

		// White ponders on 1... e5: the position after two moves.
		Step pondering = seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("g1f3", "b8c6"), true));
		assertThat(pondering.events()).singleElement().isInstanceOfSatisfying(GameEvent.PonderReceived.class, event -> {
			assertThat(event.color()).isEqualTo(Color.WHITE);
			assertThat(event.ponderMove()).isEqualTo("e7e5");
			assertThat(event.ponderSan()).isEqualTo("e5");
			assertThat(event.analysis().ply()).isEqualTo(2);
			assertThat(event.analysis().best().san()).containsExactly("Nf3", "Nc6");
		});
		now += 100;
		// Another ply, ponder output of the side to move, and an illegal ponder line are dropped.
		assertThat(seat(Color.WHITE, info(Color.WHITE, 1, 1, List.of("g1f3"), true))).isEqualTo(Step.NOTHING);
		assertThat(seat(Color.BLACK, info(Color.BLACK, 2, 1, List.of("g1f3"), true))).isEqualTo(Step.NOTHING);
		assertThat(seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("e2e4"), true))).isEqualTo(Step.NOTHING);
		// Normal output of the side not to move is still dropped.
		assertThat(seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("g1f3"), null))).isEqualTo(Step.NOTHING);

		// Black answers otherwise: the ponder move is gone.
		move(Color.BLACK, "c7c5");
		now += 100;
		assertThat(seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("g1f3"), true))).isEqualTo(Step.NOTHING);
	}

	@Test
	void ignoresAPonderMoveWhenTheGameDoesNotPonderOrTheMoveIsIllegal() {
		arbiter = arbiter(tournamentSetup(1, false));
		start();
		goSent();
		now += 10;
		seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 10, "e7e5"));

		assertThat(seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("g1f3"), true))).isEqualTo(Step.NOTHING);

		arbiter = arbiter(tournamentSetup(1, true));
		start();
		goSent();
		now += 10;
		seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 10, "e2e4"));
		assertThat(seat(Color.WHITE, info(Color.WHITE, 2, 1, List.of("g1f3"), true))).isEqualTo(Step.NOTHING);
	}

	@Test
	void anAbortWithoutALoserEndsTheGameWithoutAResultAndWithOneItIsLostByAbandonment() {
		arbiter = started(Notation.START_FEN, 60_000, 0);

		Step aborted = arbiter.on(new Input.Aborted(null, "the tournament was cancelled"), now);

		assertThat(aborted.finished().counted()).isFalse();
		assertThat(aborted.finished().termination()).isEqualTo(Termination.ABORTED);
		assertThat(aborted.messages()).extracting(Arbiter.Outgoing::message)
			.containsExactly(new End(GAME, Color.WHITE, null, Termination.ABORTED, "the tournament was cancelled"),
					new End(GAME, Color.BLACK, null, Termination.ABORTED, "the tournament was cancelled"));

		arbiter = started(Notation.START_FEN, 60_000, 0);
		Step lost = arbiter.on(new Input.Aborted(Color.BLACK, "black was withdrawn"), now);
		assertThat(lost.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(lost.finished().termination()).isEqualTo(Termination.ABANDONED);
	}

	@Test
	void playsAChess960GameWithCastlesAsKingOntoRook() {
		// #105 QNRBBNKR: White castles short with the king on g1 already, Black long
		arbiter = arbiter(new GameSetup(GAME, null, null, "1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Chess960.startFen(105), new TimeControl(60_000, 0), 1,
				false, null, null, null, Variant.CHESS960));

		Step start = arbiter.on(new Input.Start(), now);
		assertThat((Assign) start.messages().getFirst().message()).satisfies(assign -> {
			assertThat(assign.variant()).isEqualTo(Variant.CHESS960);
			assertThat(assign.startFen()).isEqualTo(Chess960.startFen(105));
		});
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		List<String> moves = List.of("f1g3", "f8g6", "g1h1", "e7e6", "a2a3", "d8e7", "b2b3", "d7d6", "h2h3", "e8d7",
				"a3a4", "g8c8");
		Step last = null;
		for (int i = 0; i < moves.size(); i++) {
			last = move(i % 2 == 0 ? Color.WHITE : Color.BLACK, moves.get(i));
			assertThat(last.finished()).isNull();
		}
		assertThat(last.events()).filteredOn(GameEvent.MoveMade.class::isInstance)
			.singleElement()
			.satisfies(event -> {
				var made = (GameEvent.MoveMade) event;
				assertThat(made.move().san()).isEqualTo("O-O-O");
				assertThat(made.fen()).isEqualTo("qnkr3r/pppbbppp/3pp1n1/8/P7/1P4NP/2PPPPP1/QNRBBRK1 w - - 1 7");
			});
		// the go after the castle carries it as king onto rook
		assertThat(last.messages().getFirst().message()).isInstanceOfSatisfying(Go.class,
				go -> assertThat(go.moves()).contains("g1h1", "g8c8"));
	}

	@Test
	void aChess960CastleThroughAnAttackedSquareIsAnIllegalMove() {
		// the rook on d8 attacks d1, which the king on b1 passes to g1
		arbiter = arbiter(new GameSetup(GAME, null, null, "1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), "3r2k1/8/8/8/8/8/8/1K5R w H - 0 1",
				new TimeControl(60_000, 0), 1, false, null, null, null, Variant.CHESS960));
		start();

		Step step = move(Color.WHITE, "b1h1");

		assertThat(step.finished().termination()).isEqualTo(Termination.RULES_INFRACTION);
		assertThat(step.finished().reason()).contains("illegal move b1h1");
	}

	private void start() {
		arbiter.on(new Input.Start(), now);
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now);
	}

	private static ch.fahsel.bestnode.protocol.Info info(Color color, int ply, int rank, List<String> pv,
			Boolean ponder) {
		return new ch.fahsel.bestnode.protocol.Info(GAME, color, ply, rank, 10, null,
				new ch.fahsel.bestnode.protocol.Score(20, null, null), null, null, null, pv, ponder);
	}

	private static GameSetup tournamentSetup(int multiPv, boolean ponder) {
		return new GameSetup(GAME, UUID.randomUUID(), "Cup", "2.1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0), multiPv,
				ponder);
	}

	private Arbiter arbiter(String fen, long initialMs, long incrementMs) {
		return arbiter(new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), fen, new TimeControl(initialMs, incrementMs)));
	}

	private Arbiter arbiter(GameSetup setup) {
		return new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE),
				color -> roundTrip.get(), Instant.now());
	}

	private Arbiter started(String fen, long initialMs, long incrementMs) {
		Arbiter started = arbiter(fen, initialMs, incrementMs);
		started.on(new Input.Start(), now);
		started.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		started.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now);
		return started;
	}

	private Step seat(Color color, ch.fahsel.bestnode.protocol.SeatMessage message) {
		return arbiter.on(new Input.FromSeat(color, message), now);
	}

	private Step goSent() {
		return arbiter.on(new Input.GoSent(), now);
	}

	/** Writes go, waits 10 ms and plays the move, as an engine that took all of the 10 ms. */
	private Step move(Color color, String uci) {
		goSent();
		now += 10;
		return seat(color, new BestMove(GAME, color, uci, 10));
	}
}
