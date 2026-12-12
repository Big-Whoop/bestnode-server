package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The tolerance budget of F12 (ADR 0022): what a side reports late is paid from its budget and credited to the
 * opponent. Peter's three examples, with the lag credit at 0, are the first tests.
 */
class ToleranceBudgetTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000012");

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	private final AtomicLong roundTrip = new AtomicLong();

	private long now;

	private Arbiter arbiter;

	@Test
	void theGainIsFivePercentOfAnAverageMoveStartingAtThreeAndCappedAtSevenGains() {
		var tolerance = ArbiterProperties.Tolerance.DEFAULT;

		assertThat(tolerance.gainMs(60_000, 0)).isEqualTo(75);
		assertThat(tolerance.gainMs(60_000, 1_000)).isEqualTo(125);
		assertThat(tolerance.gainMs(180_000, 2_000)).isEqualTo(325);
		assertThat(tolerance.gainMs(300_000, 0)).isEqualTo(375);
	}

	/** Peter's example 1: both late; each pays its own lateness, the less late one keeps the difference. */
	@ParameterizedTest(name = "ponder {0}")
	@ValueSource(booleans = { false, true })
	void bothLateEachPaysItsOwnAndTheLessLateKeepsTheDifference(boolean ponder) {
		arbiter = started(300_000, null, null, ponder);

		var white = made(play(Color.WHITE, "e2e4", 1_150, 1_000));

		assertThat(white.move().chargedMs()).isEqualTo(1_000);
		assertThat(white.move().toleranceMs()).isEqualTo(150);
		assertThat(white.move().creditMs()).isEqualTo(150);
		assertThat(white.whiteMs()).as("white gets nothing").isEqualTo(299_000);
		assertThat(white.blackMs()).isEqualTo(300_150);
		assertThat(white.whiteBudgetMs()).isEqualTo(1_125 - 150 + 375);

		var black = made(play(Color.BLACK, "e7e5", 1_050, 1_000));

		assertThat(black.move().chargedMs()).isEqualTo(1_000);
		assertThat(black.move().toleranceMs()).isEqualTo(50);
		assertThat(black.move().creditMs()).as("it only gives back part of white's credit").isZero();
		assertThat(black.blackMs()).as("net 100 ms").isEqualTo(300_000 - 1_000 + 100);
		assertThat(black.whiteMs()).isEqualTo(299_000);
		assertThat(black.blackBudgetMs()).isEqualTo(1_125 - 50 + 375);
	}

	/** Peter's example 2: the engine's measurement saves white's flag while the budget lasts. */
	@ParameterizedTest(name = "ponder {0}")
	@ValueSource(booleans = { false, true })
	void theEnginesMeasurementIsGrantedWhileTheBudgetLasts(boolean ponder) {
		arbiter = started(300_000, 1_000L, 300_000L, ponder);

		Step step = play(Color.WHITE, "e2e4", 1_050, 850);

		assertThat(step.finished()).as("the flag did not fall").isNull();
		var white = made(step);
		assertThat(white.move().toleranceMs()).isEqualTo(200);
		assertThat(white.move().chargedMs()).isEqualTo(850);
		assertThat(white.whiteMs()).isEqualTo(150);
		assertThat(white.blackMs()).isEqualTo(300_200);
	}

	/** Peter's example 3: both clocks gain; white pays for it. */
	@ParameterizedTest(name = "ponder {0}")
	@ValueSource(booleans = { false, true })
	void theLateSideIsChargedItsEngineTimeAndTheOpponentGetsTheDisagreement(boolean ponder) {
		arbiter = started(300_000, 1_000L, 300_000L, ponder);

		var white = made(play(Color.WHITE, "e2e4", 750, 500));

		assertThat(white.move().toleranceMs()).isEqualTo(250);
		assertThat(white.move().chargedMs()).isEqualTo(500);
		assertThat(white.whiteMs()).isEqualTo(500);
		assertThat(white.blackMs()).isEqualTo(300_250);
	}

	@Test
	void aDisagreementBeyondTheBudgetCreditsTheRestOfTheBudgetAndChargesTheRemainder() {
		// 60 s + 0: gain 75 ms, start 225 ms
		arbiter = started(60_000, null, null, false);

		var white = made(play(Color.WHITE, "e2e4", 2_000, 1_000));

		assertThat(white.move().toleranceMs()).isEqualTo(225);
		assertThat(white.move().chargedMs()).isEqualTo(1_775);
		assertThat(white.whiteMs()).isEqualTo(58_225);
		assertThat(white.blackMs()).isEqualTo(60_225);
		assertThat(white.whiteBudgetMs()).as("refilled by one gain").isEqualTo(75);
	}

	@Test
	void theFlagIsDecidedAfterTheRestOfTheBudgetIsCredited() {
		arbiter = started(60_000, 1_000L, 60_000L, false);
		Step saved = play(Color.WHITE, "e2e4", 1_200, 900);
		assertThat(made(saved).whiteMs()).isEqualTo(25);

		arbiter = started(60_000, 1_000L, 60_000L, false);
		Step fallen = play(Color.WHITE, "e2e4", 1_300, 900);
		assertThat(fallen.finished().result()).isEqualTo(Result.BLACK_WINS);
		assertThat(fallen.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@Test
	void theFlagFallsAfterTheRemainingTimeTheLagAllowanceAndTheBudgetLeft() {
		arbiter = started(60_000, null, null, false);
		roundTrip.set(300);

		assertThat(goSent().deadline()).isEqualTo(new Arbiter.Deadline(0, 60_000 + 300 + 225));
		play(Color.WHITE, "e2e4", 1_150, 1_000);
		play(Color.BLACK, "e7e5", 1_000, 1_000);
		assertThat(goSent().deadline().afterMs()).as("white paid 150 - 150 lag = 0, refilled by 75")
			.isEqualTo(60_000 - 1_000 + 300 + 225 + 75);
	}

	@Test
	void theBudgetPaysOnlyWhatTheLagCreditDoesNotCover() {
		arbiter = started(60_000, null, null, false);
		roundTrip.set(200);

		var white = made(play(Color.WHITE, "e2e4", 1_500, 1_000));

		assertThat(white.move().lagCreditMs()).isEqualTo(200);
		assertThat(white.move().toleranceMs()).isEqualTo(225);
		assertThat(white.move().chargedMs()).isEqualTo(1_075);
		assertThat(white.move().creditMs()).as("the lag credit is not passed on").isEqualTo(225);
	}

	@Test
	void punctualMovesRefillTheBudgetUpToItsCap() {
		arbiter = started(60_000, null, null, false);
		String[] moves = { "e2e3", "e7e6", "d2d3", "d7d6", "a2a3", "a7a6", "h2h3", "h7h6", "b2b3", "b7b6" };
		GameEvent.MoveMade last = null;
		for (int i = 0; i < moves.length; i++) {
			last = made(play(i % 2 == 0 ? Color.WHITE : Color.BLACK, moves[i], 100, 100));
		}

		assertThat(last.whiteBudgetMs()).isEqualTo(7 * 75);
		assertThat(last.blackBudgetMs()).isEqualTo(7 * 75);
	}

	@Test
	void aReplacementGameStartsWithABudgetAtItsStart() {
		arbiter = arbiter(300_000, 59_000L, 60_000L, false);

		Step start = arbiter.on(new Input.Start(), now);

		assertThat(start.events()).first().isInstanceOfSatisfying(GameEvent.GameStarted.class,
				started -> assertThat(started.budgetMs()).isEqualTo(1_125));
	}

	@Test
	void aLateMoveAfterALostConnectionIsAcceptedWithItsEngineTimeWithinTheBudget() {
		arbiter = started(180_000, null, null, false);
		goSent();
		now += 1_000;
		arbiter.on(new Input.Disconnected(Color.WHITE), now);
		now += 400;
		arbiter.on(new Input.Returned(Color.WHITE), now);
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		now += 100;

		// The engine moved after 1 s; the client could send it only after the sign-in, 1.5 s after go.
		var white = made(arbiter.on(new Input.FromSeat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_000)), now));

		assertThat(white.move().toleranceMs()).isEqualTo(500);
		assertThat(white.move().chargedMs()).isEqualTo(1_000);
		assertThat(white.fen()).isEqualTo(AFTER_E4);
		assertThat(white.blackMs()).isEqualTo(180_500);
	}

	@Test
	void theTimeASideWasAwayBeforeItsEngineGotGoIsItsClocksAloneNotADisagreement() {
		arbiter = started(180_000, null, null, false);
		arbiter.on(new Input.Disconnected(Color.BLACK), now);
		play(Color.WHITE, "e2e4", 100, 100);
		now += 2_000;
		arbiter.on(new Input.Returned(Color.BLACK), now);
		arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now);
		now += 1_000;

		var black = made(arbiter.on(new Input.FromSeat(Color.BLACK, new BestMove(GAME, Color.BLACK, "e7e5", 1_000)), now));

		assertThat(black.move().toleranceMs()).isZero();
		assertThat(black.move().chargedMs()).isEqualTo(3_000);
		assertThat(black.whiteMs()).isEqualTo(179_900);
	}

	private Step play(Color color, String uci, long serverMs, long engineMs) {
		goSent();
		now += serverMs;
		return arbiter.on(new Input.FromSeat(color, new BestMove(GAME, color, uci, engineMs)), now);
	}

	private static GameEvent.MoveMade made(Step step) {
		assertThat(step.finished()).isNull();
		return (GameEvent.MoveMade) step.events().getFirst();
	}

	private Step goSent() {
		return arbiter.on(new Input.GoSent(), now);
	}

	private Arbiter started(long initialMs, Long whiteMs, Long blackMs, boolean ponder) {
		Arbiter started = arbiter(initialMs, whiteMs, blackMs, ponder);
		started.on(new Input.Start(), now);
		started.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		started.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now);
		return started;
	}

	private Arbiter arbiter(long initialMs, Long whiteMs, Long blackMs, boolean ponder) {
		var setup = new GameSetup(GAME, UUID.randomUUID(), "Cup", "1.1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, new TimeControl(initialMs, 0), 1, ponder,
				whiteMs, blackMs, null);
		return new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30)),
				color -> roundTrip.get(), Instant.now());
	}
}
