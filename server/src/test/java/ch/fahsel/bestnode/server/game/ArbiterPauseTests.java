package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Hold;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.SeatMessage;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The arbiter under an admin's pause after current moves (F24). */
class ArbiterPauseTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000024");

	private static final ArbiterProperties PROPERTIES = new ArbiterProperties(Duration.ofSeconds(1),
			Duration.ofSeconds(30), new ArbiterProperties.Tolerance(0, 40, 0, 0));

	private static final GameSetup SETUP = new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
			new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(60_000, 0));

	private static final ArbiterProperties WITH_TOLERANCE = new ArbiterProperties(Duration.ofSeconds(1),
			Duration.ofSeconds(30), new ArbiterProperties.Tolerance(5, 40, 3, 7));

	private static final Instant SINCE = Instant.parse("2026-12-26T02:00:00Z");

	private long now;

	private Arbiter arbiter;

	@Test
	void holdsTheGameAfterTheMoveUnderWayAndItsClocksStand() {
		started();
		on(new Input.GoSent());

		assertThat(on(new Input.Freeze(Holding.FROZEN))).isEqualTo(Step.NOTHING);
		now += 1_000;
		Step held = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_000));

		assertThat(held.messages()).extracting(Arbiter.Outgoing::message)
			.containsExactly(new Hold(GAME, Color.WHITE), new Hold(GAME, Color.BLACK));
		assertThat(held.goSent()).isFalse();
		assertThat(held.deadline()).isNull();
		assertThat(held.events()).extracting(Object::getClass)
			.containsExactly(GameEvent.MoveMade.class, GameEvent.GameHeld.class);
		// an hour later black's clock has not moved
		now += 3_600_000;
		Step resumed = on(new Input.Freeze(Holding.FREE));
		assertThat(resumed.messages()).singleElement()
			.isEqualTo(new Arbiter.Outgoing(Color.BLACK, new Go(GAME, Color.BLACK, List.of("e2e4"), 59_000, 60_000, 0, 0)));
		assertThat(resumed.events()).singleElement().isInstanceOf(GameEvent.GameResumed.class);
		assertThat(((GameEvent.GameResumed) resumed.events().getFirst()).pause().ply()).isEqualTo(1);
		assertThat(on(new Input.GoSent()).deadline()).isNotNull();
	}

	@Test
	void aGameFrozenBeforeItsFirstMoveIsHeldOnceItsEnginesAreReady() {
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, Instant.now());
		on(new Input.Freeze(Holding.FROZEN));
		on(new Input.Start());
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));

		Step held = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(held.goSent()).isFalse();
		assertThat(held.messages()).extracting(Arbiter.Outgoing::message).allMatch(Hold.class::isInstance).hasSize(2);
		assertThat(on(new Input.Freeze(Holding.FREE)).messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Go.class));
	}

	@Test
	void aHeldGameWaitsForAClientThatLeftUntilItIsBack() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.BLACK));

		Step resumed = on(new Input.Freeze(Holding.FREE));
		assertThat(resumed.messages()).isEmpty();
		assertThat(resumed.events()).isEmpty();

		assertThat(on(new Input.Returned(Color.BLACK)).messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Assign.class));
		Step back = seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(back.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Go.class));
		assertThat(back.events()).extracting(Object::getClass)
			.containsExactly(GameEvent.SeatBack.class, GameEvent.GameResumed.class);
	}

	@Test
	void aClientBackWhileTheGameIsStillFrozenIsToldToHold() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Returned(Color.BLACK));

		Step back = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(back.messages()).singleElement()
			.isEqualTo(new Arbiter.Outgoing(Color.BLACK, new Hold(GAME, Color.BLACK)));
		assertThat(back.goSent()).isFalse();
	}

	@Test
	void aSeatReleasedWhileHeldIsNoFailureAndGetsAFreshEngineOnResume() {
		heldAfterWhitesMove();

		Step released = seat(Color.BLACK, new End(GAME, Color.BLACK, null, null, "released by its owner"));
		assertThat(released).isEqualTo(Step.NOTHING);

		Step resumed = on(new Input.Freeze(Holding.FREE));
		assertThat(resumed.messages()).singleElement().satisfies(outgoing -> {
			assertThat(outgoing.to()).isEqualTo(Color.BLACK);
			assertThat(outgoing.message()).isInstanceOf(Assign.class);
		});
		assertThat(resumed.goSent()).isFalse();
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(go.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Go.class));
	}

	@Test
	void aGameWhoseSideCameBackDuringPlayGoesOnAfterItsPause() {
		started();
		on(new Input.GoSent());
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Returned(Color.BLACK));
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		on(new Input.Freeze(Holding.FROZEN));
		now += 1_000;
		seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_000));

		Step resumed = on(new Input.Freeze(Holding.FREE));

		assertThat(resumed.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Go.class));
	}

	@Test
	void aSeatReleasedAfterTheResumeIsAssignedAgainAtOnce() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.WHITE));
		on(new Input.Freeze(Holding.FREE));

		Step released = seat(Color.BLACK, new End(GAME, Color.BLACK, null, null, "released by its owner"));

		assertThat(released.messages()).singleElement().satisfies(outgoing -> {
			assertThat(outgoing.to()).isEqualTo(Color.BLACK);
			assertThat(outgoing.message()).isInstanceOf(Assign.class);
		});
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		on(new Input.Returned(Color.WHITE));
		Step go = seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		assertThat(go.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message()).isInstanceOf(Go.class));
	}

	@Test
	void aStopWhileHeldEndsTheGameSilentlyToContinueAsTheSameGame() {
		heldAfterWhitesMove();

		Step stopped = on(new Input.Interrupted("the server stops"));

		assertThat(stopped.messages()).isEmpty();
		assertThat(stopped.events()).isEmpty();
		assertThat(stopped.finished().held()).isTrue();
		assertThat(stopped.finished().moves()).extracting(PlayedMove::uci).containsExactly("e2e4");
	}

	@Test
	void anInterruptedGameKeepsItsPausesForThePgn() {
		heldAfterWhitesMove();
		on(new Input.Freeze(Holding.FREE));

		Step interrupted = on(new Input.Interrupted("the server stops"));

		assertThat(interrupted.finished().held()).isFalse();
		assertThat(interrupted.finished().pauses()).singleElement()
			.satisfies(pause -> assertThat(pause.ply()).isEqualTo(1));
	}

	@Test
	void aGameARestartFoundHeldContinuesAsTheSameGame() {
		var e4 = new PlayedMove("e2e4", "e4", 58_000, 2_000, 0, null, 0, 0);
		var e5 = new PlayedMove("e7e5", "e5", 57_000, 3_000, 0, null, 0, 0);
		Instant since = Instant.parse("2026-12-14T02:00:00Z");
		var restored = new RunningGame(SETUP, Instant.parse("2026-12-14T01:50:00Z"),
				"rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e6 0 2", 58_000, 57_000, List.of(e4, e5), since,
				List.of());
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, restored.startedAt(), false, TablebaseProbe.NONE,
				restored);

		Step start = on(new Input.Start());

		assertThat(start.messages()).extracting(Arbiter.Outgoing::message).allMatch(Assign.class::isInstance).hasSize(2);
		assertThat(start.events()).extracting(Object::getClass)
			.containsExactly(GameEvent.GameStarted.class, GameEvent.MoveMade.class, GameEvent.MoveMade.class,
					GameEvent.GameHeld.class);
		assertThat(((GameEvent.GameHeld) start.events().getLast()).since()).isEqualTo(since);
		on(new Input.Freeze(Holding.FREE));
		assertThat(seat(Color.WHITE, new Ready(GAME, Color.WHITE)).messages()).isEmpty();
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));
		assertThat(go.messages()).singleElement()
			.isEqualTo(new Arbiter.Outgoing(Color.WHITE,
					new Go(GAME, Color.WHITE, List.of("e2e4", "e7e5"), 58_000, 57_000, 0, 0)));
		// the game ends later with its pause in the record
		Step resign = seat(Color.WHITE, new End(GAME, Color.WHITE, null, Termination.ABANDONED, "gone"));
		assertThat(resign.finished().pauses()).singleElement()
			.satisfies(pause -> assertThat(pause.from()).isEqualTo(since));
	}

	@Test
	void aRestoredGameWrittenBeforeItsClockWasKeptCountsFromItsAssignment() {
		var e4 = new PlayedMove("e2e4", "e4", 58_000, 2_000, 0, null, 0, 0);
		Instant assigned = Instant.parse("2026-12-14T01:50:00Z");
		var restored = new RunningGame(SETUP, assigned, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
				58_000, 60_000, List.of(e4), Instant.parse("2026-12-14T02:00:00Z"), List.of());
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, assigned, false, TablebaseProbe.NONE, restored);

		Step start = on(new Input.Start());
		on(new Input.Freeze(Holding.FREE));
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(((GameEvent.GameStarted) start.events().getFirst()).header().playStartedAt()).isEqualTo(assigned);
		assertThat(go.events()).noneMatch(GameEvent.PlayStarted.class::isInstance);
	}

	@Test
	void aRestoredGameHeldAfterItsBookMovesStartsItsClockWhenItGoesOn() {
		Instant assigned = Instant.parse("2026-12-14T01:50:00Z");
		var restored = new RunningGame(SETUP, assigned, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1",
				60_000, 60_000, List.of(PlayedMove.book("e2e4", "e4", 60_000)), Instant.parse("2026-12-14T02:00:00Z"),
				List.of());
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, assigned, false, TablebaseProbe.NONE, restored);

		Step start = on(new Input.Start());
		on(new Input.Freeze(Holding.FREE));
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		Step go = seat(Color.BLACK, new Ready(GAME, Color.BLACK));

		assertThat(((GameEvent.GameStarted) start.events().getFirst()).header().playStartedAt()).isNull();
		assertThat(go.events()).filteredOn(GameEvent.PlayStarted.class::isInstance)
			.singleElement()
			.satisfies(started -> assertThat(((GameEvent.PlayStarted) started).at()).isAfter(assigned));
	}

	/** F53: a server that has just started answers slowly; nobody pays for that, not even with 100 ms left. */
	@Test
	void whatTheServerIsSlowAtTheFirstMoveAfterAHoldIsNotCharged() {
		arbiter = new Arbiter(SETUP, WITH_TOLERANCE, color -> 0, SINCE, false, TablebaseProbe.NONE, restored(100, 100));
		goesOnAfterTheRestart();
		Step go = on(new Input.GoSent());
		assertThat(go.deadline().afterMs()).as("the flag falls 5 s later").isGreaterThanOrEqualTo(5_100);

		now += 4_050;
		Step black = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "g1f3", 50));

		assertThat(black.messages().getFirst().message()).isEqualTo(new Go(GAME, Color.BLACK,
				List.of("e2e4", "e7e5", "g1f3"), 50, 100, 0, 0));
		on(new Input.GoSent());
		now += 4_020;
		Step white = seat(Color.BLACK, new BestMove(GAME, Color.BLACK, "b8c6", 20));
		assertThat(white.messages().getFirst().message()).isEqualTo(new Go(GAME, Color.WHITE,
				List.of("e2e4", "e7e5", "g1f3", "b8c6"), 50, 80, 0, 0));
		// only the first move of each side: the next deadline is the usual one again
		assertThat(on(new Input.GoSent()).deadline().afterMs()).isLessThan(5_000);
	}

	/** F53: the allowance is for the delay, not for the engine, and it ends after 5 s. */
	@Test
	void anEngineStillPaysItsOwnTimeAndDelaysBeyondTheAllowance() {
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, SINCE, false, TablebaseProbe.NONE, restored(58_000, 57_000));
		goesOnAfterTheRestart();
		on(new Input.GoSent());

		now += 9_000;
		Step black = seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "g1f3", 3_000));

		// 9 s measured, 3 s the engine's, 5 s forgiven: 4 s are charged
		assertThat(black.messages().getFirst().message()).isEqualTo(new Go(GAME, Color.BLACK,
				List.of("e2e4", "e7e5", "g1f3"), 54_000, 57_000, 0, 0));
	}

	/** F53: a client that the update cut off did not come back: the held game ends as a draw, a running one does not. */
	@Test
	void onlyAHeldGameEndsAsADrawBecauseItsClientDidNotComeBack() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Freeze(Holding.FREE));

		Step drawn = on(new Input.Freeze(Holding.NOT_CONTINUED));

		assertThat(drawn.finished().result()).isEqualTo(Result.DRAW);
		assertThat(drawn.finished().reason()).isEqualTo("not continued after an update");

		started();
		on(new Input.GoSent());
		assertThat(on(new Input.Freeze(Holding.NOT_CONTINUED))).isEqualTo(Step.NOTHING);
	}

	/** F53: the machine may start twice in a row; the held game is not interrupted by the stop in between. */
	@Test
	void aRestoredGameStaysHeldWhenTheServerStopsBeforeItWasAssignedAgain() {
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, SINCE, false, TablebaseProbe.NONE, restored(58_000, 57_000));

		Step stopped = on(new Input.Interrupted("the server stops"));

		assertThat(stopped.finished().held()).isTrue();
		assertThat(stopped.finished().interruption()).isNull();
		assertThat(stopped.events()).isEmpty();
	}

	@Test
	void aSideThatIsBackButStillLoadingIsWaitedForAlsoWithoutTheAwayOne() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.WHITE));
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Freeze(Holding.FREE));
		on(new Input.Returned(Color.BLACK));

		Step loading = on(new Input.Freeze(Holding.FREE_WITHOUT_AWAY));
		assertThat(loading.deadline()).as("black's clock stands while its engine loads").isNull();
		assertThat(seat(Color.BLACK, new Ready(GAME, Color.BLACK)).messages())
			.anyMatch(outgoing -> outgoing.message() instanceof Go);
	}

	@Test
	void aSideThatLeavesWhileLoadingDoesNotKeepTheGameHeld() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.WHITE));
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Freeze(Holding.FREE));
		on(new Input.Returned(Color.BLACK));
		on(new Input.Freeze(Holding.FREE_WITHOUT_AWAY));

		assertThat(on(new Input.Disconnected(Color.BLACK)).events()).anyMatch(GameEvent.GameResumed.class::isInstance);
	}

	/** Its client is there, only its engine is not: no clock runs for it, and it gets another engine. */
	@Test
	void aSideWhoseEngineEndsWhileLoadingGetsAnotherOne() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.WHITE));
		on(new Input.Disconnected(Color.BLACK));
		on(new Input.Freeze(Holding.FREE));
		on(new Input.Returned(Color.BLACK));
		Step ended = seat(Color.BLACK, new End(GAME, Color.BLACK, null, Termination.ABORTED, "the engine exited"));
		assertThat(ended.messages()).as("not started over and over").isEmpty();

		Step again = on(new Input.Freeze(Holding.FREE_WITHOUT_AWAY));

		assertThat(again.deadline()).as("black's clock stands").isNull();
		assertThat(again.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.to()).isEqualTo(Color.BLACK));
		assertThat(seat(Color.BLACK, new Ready(GAME, Color.BLACK)).messages())
			.anyMatch(outgoing -> outgoing.message() instanceof Go);
	}

	/** F53: a client that was away before the update is not waited for any longer than before: its clock runs. */
	@Test
	void aReleasedSeatWhoseClientIsAwayDoesNotKeepTheGameHeld() {
		heldAfterWhitesMove();
		seat(Color.BLACK, new End(GAME, Color.BLACK, null, null, "released by its owner"));
		on(new Input.Disconnected(Color.BLACK));
		assertThat(on(new Input.Freeze(Holding.FREE)).goSent()).isFalse();

		Step away = on(new Input.Freeze(Holding.FREE_WITHOUT_AWAY));

		assertThat(away.events()).anyMatch(GameEvent.GameResumed.class::isInstance);
		assertThat(on(new Input.Returned(Color.BLACK)).messages()).as("a fresh engine once it is back")
			.anyMatch(outgoing -> outgoing.message() instanceof Assign);
	}

	@Test
	void aGameHeldForAClientThatWasAwayBeforeGoesOnWithItsClockRunning() {
		heldAfterWhitesMove();
		on(new Input.Disconnected(Color.BLACK));
		assertThat(on(new Input.Freeze(Holding.FREE)).goSent()).isFalse();

		Step away = on(new Input.Freeze(Holding.FREE_WITHOUT_AWAY));

		assertThat(away.events()).anyMatch(GameEvent.GameResumed.class::isInstance);
		assertThat(away.deadline()).as("black's clock runs").isNotNull();
	}

	private void goesOnAfterTheRestart() {
		on(new Input.Start());
		on(new Input.Freeze(Holding.FREE));
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
	}

	private static RunningGame restored(long whiteMs, long blackMs) {
		return new RunningGame(SETUP, SINCE, "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq e6 0 2", whiteMs,
				blackMs, List.of(new PlayedMove("e2e4", "e4", whiteMs, 2_000, 0, null, 0, 0),
						new PlayedMove("e7e5", "e5", blackMs, 3_000, 0, null, 0, 0)), SINCE, List.of());
	}

	private void heldAfterWhitesMove() {
		started();
		on(new Input.Freeze(Holding.FROZEN));
		on(new Input.GoSent());
		now += 1_000;
		seat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_000));
	}

	private void started() {
		arbiter = new Arbiter(SETUP, PROPERTIES, color -> 0, Instant.now());
		on(new Input.Start());
		seat(Color.WHITE, new Ready(GAME, Color.WHITE));
		seat(Color.BLACK, new Ready(GAME, Color.BLACK));
	}

	private Step on(Input input) {
		return arbiter.on(input, now);
	}

	private Step seat(Color color, SeatMessage message) {
		return on(new Input.FromSeat(color, message));
	}
}
