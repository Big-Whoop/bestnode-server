package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/** The arbiter driven by Reactor, in virtual time. */
class GameRunnerTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000003");

	private final FakeSeat white = new FakeSeat();

	private final FakeSeat black = new FakeSeat();

	private final GameEvents events = new GameEvents();

	private final FakeDirectory directory = new FakeDirectory();

	private final GameRunner runner = new GameRunner(
			new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30)), events, directory, GameJournal.NONE);

	private final GameSetup setup = new GameSetup(GAME, 1,
			new TestPlayer("w", new TestPlayer("w", "one").engine(), (game, color) -> white),
			new TestPlayer("b", new TestPlayer("b", "two").engine(), (game, color) -> black), Notation.START_FEN,
			new TimeControl(60_000, 1_000));

	@Test
	void chargesTheMeasuredTimeLessTheRoundTripAndFlagsALateSide() {
		white.roundTrip = 200;
		black.roundTrip = 50;

		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(this::bothReady)
			.then(() -> assertThat(white.last()).isInstanceOf(Go.class))
			.thenAwait(Duration.ofMillis(1_500))
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "e2e4", 1_400)))
			.then(() -> assertThat(black.last())
				.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4"), 59_600, 60_000, 1_000, 1_000)))
			.thenAwait(Duration.ofMillis(60_049))
			.then(() -> assertThat(black.sent).noneMatch(End.class::isInstance))
			.thenAwait(Duration.ofMillis(1))
			.assertNext(game -> {
				assertThat(game.result()).isEqualTo(Result.WHITE_WINS);
				assertThat(game.termination()).isEqualTo(Termination.TIME_FORFEIT);
				assertThat(game.moves()).containsExactly(new PlayedMove("e2e4", "e4", 59_600, 1_400, 100, null));
			})
			.verifyComplete();
		assertThat(black.sent.subList(black.sent.size() - 2, black.sent.size())).first()
			.isEqualTo(new Stop(GAME, Color.BLACK));
		assertThat(white.last()).isInstanceOf(End.class);
	}

	@Test
	void aLostConnectionThatIsNotBackInTimeInterruptsTheGame() {
		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(this::bothReady)
			.then(black::disconnect)
			.thenAwait(Duration.ofMillis(2_999))
			.expectNoEvent(Duration.ofMillis(1))
			.thenAwait(Duration.ofMillis(1))
			.assertNext(game -> {
				assertThat(game.result()).isNull();
				assertThat(game.termination()).isEqualTo(Termination.ABORTED);
				assertThat(game.interruption().by()).isEqualTo(Color.BLACK);
			})
			.verifyComplete();
	}

	@Test
	void aClientBackInTimeGetsItsSeatOnTheNewConnection() {
		var again = new FakeSeat();
		var blackAgain = new TestPlayer("b", new TestPlayer("b", "two").engine(), (game, color) -> again);
		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(this::bothReady)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "e2e4", 0)))
			.then(black::disconnect)
			.thenAwait(Duration.ofSeconds(1))
			.then(() -> directory.connect(blackAgain))
			.then(() -> assertThat(again.last()).isInstanceOf(Assign.class))
			.then(() -> again.client(new Ready(GAME, Color.BLACK)))
			.then(() -> assertThat(again.last()).isInstanceOfSatisfying(Go.class,
					go -> assertThat(go.moves()).containsExactly("e2e4")))
			.thenAwait(Duration.ofSeconds(10))
			.then(() -> again.client(new End(GAME, Color.BLACK, null, null, "engine exited")))
			.assertNext(game -> assertThat(game.result()).isEqualTo(Result.WHITE_WINS))
			.verifyComplete();
	}

	@Test
	void anInterruptionStopsTheGameWhereItIs() {
		StepVerifier.withVirtualTime(() -> runner.play(setup, Mono.delay(Duration.ofSeconds(5))
			.thenReturn(GameRunner.Abort.interruption("the server restarted"))))
			.then(this::bothReady)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "e2e4", 0)))
			.thenAwait(Duration.ofSeconds(5))
			.assertNext(game -> {
				assertThat(game.interruption().byServer()).isTrue();
				assertThat(game.moves()).hasSize(1);
			})
			.verifyComplete();
		assertThat(white.last()).isInstanceOf(End.class);
	}

	@Test
	void aSideThatIsNotReadyInTimeLoses() {
		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(() -> white.client(new Ready(GAME, Color.WHITE)))
			.thenAwait(Duration.ofSeconds(30))
			.assertNext(game -> {
				assertThat(game.result()).isEqualTo(Result.WHITE_WINS);
				assertThat(game.reason()).isEqualTo("black's engine did not get ready in time");
			})
			.verifyComplete();
	}

	@Test
	void publishesTheGameAsEvents() {
		StepVerifier.withVirtualTime(() -> events.events().take(3))
			.then(() -> runner.play(setup).subscribe())
			.then(this::bothReady)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "f2f3", 0)))
			.then(() -> black.client(new End(GAME, Color.BLACK, null, null, "engine exited")))
			.assertNext(event -> assertThat(event).isInstanceOf(GameEvent.GameStarted.class))
			.assertNext(event -> assertThat(event).isInstanceOf(GameEvent.MoveMade.class))
			.assertNext(event -> assertThat(((GameEvent.GameEnded) event).termination())
				.isEqualTo(Termination.ABANDONED))
			.verifyComplete();
	}

	private void bothReady() {
		white.client(new Ready(GAME, Color.WHITE));
		black.client(new Ready(GAME, Color.BLACK));
	}
}
