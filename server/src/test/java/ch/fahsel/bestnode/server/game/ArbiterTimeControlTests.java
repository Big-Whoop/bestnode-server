package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.TimeControl.Stage;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The clocks of F35: stages, time per move and time odds. */
class ArbiterTimeControlTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000035");

	private static final ArbiterProperties.Tolerance NO_TOLERANCE = new ArbiterProperties.Tolerance(0, 40, 0, 0);

	/** Two moves in 10 s, then the rest of the game in 5 s with 1 s increment. */
	private static final TimeControl TWO_STAGES = TimeControl
		.clock(List.of(new Stage(2, 10_000, 0), new Stage(null, 5_000, 1_000)));

	private long now;

	private Arbiter arbiter;

	@Test
	void theNextStageComesWithTheMoveThatCompletesAStageAndGoCountsTheMovesDown() {
		Go first = started(setup(TWO_STAGES));
		assertThat(first).isEqualTo(new Go(GAME, Color.WHITE, List.of(), 10_000, 10_000, 0, 0, 2, null));

		Go toBlack = move(Color.WHITE, "g1f3", 10);
		assertThat(toBlack.movesToGo()).isEqualTo(2);
		assertThat(toBlack.whiteMs()).isEqualTo(9_990);
		Go toWhite = move(Color.BLACK, "b8c6", 10);
		assertThat(toWhite.movesToGo()).isEqualTo(1);

		// white's second move completes stage 1: stage 2's 5 s come with it, its increment from the next move on
		toBlack = move(Color.WHITE, "f3g1", 10);
		assertThat(toBlack.whiteMs()).isEqualTo(9_980 + 5_000);
		assertThat(toBlack.whiteIncrementMs()).isEqualTo(1_000);
		assertThat(toBlack.blackIncrementMs()).isZero();
		assertThat(toBlack.movesToGo()).isEqualTo(1);
		toWhite = move(Color.BLACK, "c6b8", 10);
		assertThat(toWhite.movesToGo()).isNull();
		assertThat(toWhite.blackMs()).isEqualTo(9_980 + 5_000);

		toBlack = move(Color.WHITE, "g1f3", 10);
		assertThat(toBlack.whiteMs()).isEqualTo(14_980 - 10 + 1_000);
	}

	@Test
	void aLastStageWithMovesRepeats() {
		var period = TimeControl.clock(List.of(new Stage(2, 10_000, 0)));
		started(setup(period));
		move(Color.WHITE, "g1f3", 10);
		move(Color.BLACK, "b8c6", 10);
		Go toBlack = move(Color.WHITE, "f3g1", 10);
		assertThat(toBlack.whiteMs()).isEqualTo(9_980 + 10_000);
		Go toWhite = move(Color.BLACK, "c6b8", 10);
		assertThat(toWhite.movesToGo()).isEqualTo(2);
	}

	@Test
	void timePerMoveStartsEveryMoveAfreshAndCarriesNothingOver() {
		Go first = started(setup(TimeControl.moveTime(1_000)));
		assertThat(first.moveTimeMs()).isEqualTo(1_000);
		assertThat(first.movesToGo()).isNull();

		Go toBlack = move(Color.WHITE, "e2e4", 300);
		assertThat(toBlack.moveTimeMs()).isEqualTo(1_000);
		Go toWhite = move(Color.BLACK, "e7e5", 10);
		assertThat(toWhite.moveTimeMs()).isEqualTo(1_000);
		assertThat(toWhite.whiteMs()).isEqualTo(1_000);
	}

	@Test
	void aMoveBeyondItsTimePerMoveLosesOnTime() {
		started(setup(TimeControl.moveTime(1_000)));
		arbiter.on(new Input.GoSent(), now);
		now += 1_001;

		Step late = arbiter.on(new Input.FromSeat(Color.WHITE, new BestMove(GAME, Color.WHITE, "e2e4", 1_001)), now);

		assertThat(late.finished()).isNotNull();
		assertThat(late.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@Test
	void theBudgetPaysAnEngineThatOverrunsItsTimePerMoveByALittle() {
		// 5 % of 1 s gains 50 ms a move; the budget starts with three gains, 150 ms
		tolerance = ArbiterProperties.Tolerance.DEFAULT;
		started(setup(TimeControl.moveTime(1_000)));
		Go toBlack = move(Color.WHITE, "e2e4", 1_100);
		assertThat(toBlack.whiteMs()).isEqualTo(1_000);
		move(Color.BLACK, "e7e5", 500);
		// 150 - 100 + 50 = 100 ms left: 120 ms over is too much
		arbiter.on(new Input.GoSent(), now);
		now += 1_120;
		Step late = arbiter.on(new Input.FromSeat(Color.WHITE, new BestMove(GAME, Color.WHITE, "g1f3", 1_120)), now);
		assertThat(late.finished().termination()).isEqualTo(Termination.TIME_FORFEIT);
	}

	@Test
	void eachSideHasItsOwnClockWithTimeOdds() {
		var setup = setup(new TimeControl(10_000, 100)).withBlackTimeControl(new TimeControl(10_000, 100).scaled(200));
		arbiter = arbiter(setup);
		Step start = arbiter.on(new Input.Start(), now);
		assertThat(((Assign) start.messages().get(1).message()).timeControl(Color.BLACK))
			.isEqualTo(new TimeControl(20_000, 200));
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		Go first = (Go) arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now)
			.messages()
			.getFirst()
			.message();
		assertThat(first).isEqualTo(new Go(GAME, Color.WHITE, List.of(), 10_000, 20_000, 100, 200));

		move(Color.WHITE, "e2e4", 10);
		Go toWhite = move(Color.BLACK, "e7e5", 10);
		assertThat(toWhite.blackMs()).isEqualTo(20_000 - 10 + 200);
	}

	@Test
	void aReplacementGameGoesOnInTheStageItsPartsReached() {
		started(setup(TWO_STAGES).withStartClockMoves(1, 1));
		Go toBlack = move(Color.WHITE, "g1f3", 10);
		assertThat(toBlack.whiteMs()).isEqualTo(9_990 + 5_000);
		assertThat(toBlack.movesToGo()).isEqualTo(1);
	}

	@Test
	void aWrittenGameCountsItsClockMovesWithoutBookMoves() {
		var setup = setup(TWO_STAGES).withStartClockMoves(3, null);
		var running = new RunningGame(setup, Instant.now(), Notation.START_FEN, 1, 1,
				List.of(PlayedMove.book("e2e4", "e4", 10_000), PlayedMove.book("e7e5", "e5", 10_000),
						new PlayedMove("g1f3", "Nf3", 9_000, 1_000, 0, null),
						new PlayedMove("b8c6", "Nc6", 9_000, 1_000, 0, null),
						new PlayedMove("f1c4", "Bc4", 8_000, 1_000, 0, null)));

		assertThat(running.clockMoves(Color.WHITE)).isEqualTo(3 + 2);
		assertThat(running.clockMoves(Color.BLACK)).isEqualTo(1);
		Interruption at = running.interrupted("restart", Instant.now()).interruption();
		assertThat(at.whiteClockMoves()).isEqualTo(5);
		assertThat(at.blackClockMoves()).isEqualTo(1);
	}

	@Test
	void theBudgetGainsFivePercentOfTheEstimatedMove() {
		var tolerance = ArbiterProperties.Tolerance.DEFAULT;
		assertThat(tolerance.gainMs(new TimeControl(60_000, 1_000))).isEqualTo(tolerance.gainMs(60_000, 1_000));
		assertThat(tolerance.gainMs(TimeControl.moveTime(2_000))).isEqualTo(100);
	}

	private GameSetup setup(TimeControl control) {
		return new GameSetup(GAME, 1, new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), Notation.START_FEN, control);
	}

	private ArbiterProperties.Tolerance tolerance = NO_TOLERANCE;

	private Arbiter arbiter(GameSetup setup) {
		return new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), tolerance),
				color -> 0, Instant.now());
	}

	/** Starts the game; the first {@code go}. */
	private Go started(GameSetup setup) {
		arbiter = arbiter(setup);
		arbiter.on(new Input.Start(), now);
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		return (Go) arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now)
			.messages()
			.getFirst()
			.message();
	}

	/** Writes go, waits {@code ms} and plays the move as an engine that took all of it; the next {@code go}. */
	private Go move(Color color, String uci, long ms) {
		arbiter.on(new Input.GoSent(), now);
		now += ms;
		return (Go) arbiter.on(new Input.FromSeat(color, new BestMove(GAME, color, uci, ms)), now)
			.messages()
			.getFirst()
			.message();
	}
}
