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
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.reactive.BlockingEdge;
import ch.fahsel.bestnode.server.tablebase.TablebaseProperties;
import ch.fahsel.bestnode.server.tablebase.Tablebases;
import ch.fahsel.bestnode.server.tablebase.TestTables;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

/** The arbiter driven by Reactor, in virtual time. */
class GameRunnerTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000003");

	private final FakeSeat white = new FakeSeat();

	private final FakeSeat black = new FakeSeat();

	private static final BlockingEdge EDGE = new BlockingEdge();

	private static final Tablebases NO_TABLES = Tablebases.withoutDownloads(new TablebaseProperties(List.of(), 7), EDGE);

	private final GameEvents events = new GameEvents();

	private final FakeDirectory directory = new FakeDirectory();

	private final GameRunner runner = new GameRunner(
			new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30)), events, directory, GameJournal.NONE,
			StartGate.NONE, NO_TABLES, EDGE);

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
			// black's flag falls at 60 s + its round trip + its tolerance budget, 375 ms at 60 + 1 (F12)
			.thenAwait(Duration.ofMillis(60_424))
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
	void aLostConnectionCostsTheSideOnlyItsClock() {
		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(this::bothReady)
			.then(black::disconnect)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "e2e4", 0)))
			.thenAwait(Duration.ofMillis(60_374))
			.expectNoEvent(Duration.ofMillis(1))
			.thenAwait(Duration.ofMillis(1))
			.assertNext(game -> {
				assertThat(game.result()).isEqualTo(Result.WHITE_WINS);
				assertThat(game.termination()).isEqualTo(Termination.TIME_FORFEIT);
				assertThat(game.interruption()).isNull();
			})
			.verifyComplete();
	}

	@Test
	void aGameStartsWithoutAnEngineThatIsAwayAndItTakesItsSeatWhenItsClientIsBack() {
		var again = new FakeSeat();
		var blackAgain = new TestPlayer("b", new TestPlayer("b", "two").engine(), (game, color) -> again);
		var withoutBlack = new GameSetup(GAME, 1, setup.white(), new AwayPlayer("b", blackAgain.engine()),
				Notation.START_FEN, new TimeControl(60_000, 1_000));
		StepVerifier.withVirtualTime(() -> runner.play(withoutBlack))
			.then(() -> assertThat(white.last()).isInstanceOf(Assign.class))
			.then(() -> white.client(new Ready(GAME, Color.WHITE)))
			.then(() -> assertThat(white.last()).isInstanceOf(Go.class))
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "e2e4", 0)))
			.thenAwait(Duration.ofSeconds(5))
			.then(() -> directory.connect(blackAgain))
			.then(() -> assertThat(again.last()).isInstanceOf(Assign.class))
			.then(() -> again.client(new Ready(GAME, Color.BLACK)))
			.then(() -> assertThat(again.last())
				.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4"), 61_000, 55_000, 1_000, 1_000)))
			.then(() -> again.client(new End(GAME, Color.BLACK, null, null, "engine exited")))
			.assertNext(game -> assertThat(game.result()).isEqualTo(Result.WHITE_WINS))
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
		StepVerifier.withVirtualTime(() -> events.events().take(4))
			.then(() -> runner.play(setup).subscribe())
			.then(this::bothReady)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "f2f3", 0)))
			.then(() -> black.client(new End(GAME, Color.BLACK, null, null, "engine exited")))
			.assertNext(event -> assertThat(event).isInstanceOf(GameEvent.GameStarted.class))
			.assertNext(event -> assertThat(event).isInstanceOf(GameEvent.PlayStarted.class))
			.assertNext(event -> assertThat(event).isInstanceOf(GameEvent.MoveMade.class))
			.assertNext(event -> assertThat(((GameEvent.GameEnded) event).termination())
				.isEqualTo(Termination.ABANDONED))
			.verifyComplete();
	}

	@Test
	void theFirstGoWaitsForTheStartGate() {
		Sinks.Empty<Void> followersThere = Sinks.empty();
		var held = new GameRunner(new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30)), events,
				directory, GameJournal.NONE, (game, wait) -> followersThere.asMono(), NO_TABLES, EDGE);

		StepVerifier.withVirtualTime(() -> held.play(setup, Mono.never(), Duration.ofSeconds(20)))
			.then(this::bothReady)
			.thenAwait(Duration.ofSeconds(5))
			.then(() -> assertThat(white.sent).noneMatch(Go.class::isInstance))
			.then(followersThere::tryEmitEmpty)
			.then(() -> assertThat(white.last()).isEqualTo(new Go(GAME, Color.WHITE, List.of(), 60_000, 60_000, 1_000, 1_000)))
			.thenCancel()
			.verify();
	}

	/** F53: right after an update the lag credit must be there from the first move. */
	@Test
	void theFirstGoWaitsUntilBothRoundTripsAreMeasured() {
		Sinks.Empty<Void> pong = Sinks.empty();
		black.measured = pong.asMono();

		StepVerifier.withVirtualTime(() -> runner.play(setup))
			.then(this::bothReady)
			.thenAwait(Duration.ofSeconds(5))
			.then(() -> assertThat(white.sent).noneMatch(Go.class::isInstance))
			.then(pong::tryEmitEmpty)
			.then(() -> assertThat(white.last()).isInstanceOf(Go.class))
			.thenCancel()
			.verify();
	}

	@Test
	void aMoveOfAGameWithTablebasesGoesToTheArbiterOnAVirtualThread() {
		var tables = Tablebases.withoutDownloads(new TablebaseProperties(List.of(TestTables.directory()), 7), EDGE);
		// listed first, so that the game subscribes to its seats at once
		StepVerifier.create(tables.pieces()).expectNext(3).verifyComplete();
		var withTables = new GameRunner(new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30)), events,
				directory, GameJournal.NONE, StartGate.NONE, tables, EDGE);
		var rules = new Adjudication(null, null, null,
				new Adjudication.TablebaseRule(5, Adjudication.Results.ALL, false));
		var game = new GameSetup(GAME, UUID.randomUUID(), "Cup", "1.1.1", setup.white(), setup.black(),
				"4k3/8/8/8/8/8/3r4/3QK3 w - - 5 1", new TimeControl(60_000, 1_000), 1, false, null, null, null,
				Variant.STANDARD, rules, null);

		StepVerifier.create(withTables.play(game))
			.then(this::bothReady)
			.then(() -> white.client(new BestMove(GAME, Color.WHITE, "d1d2", 100)))
			.assertNext(finished -> {
				assertThat(finished.result()).isEqualTo(Result.WHITE_WINS);
				assertThat(finished.termination()).isEqualTo(Termination.ADJUDICATION);
				assertThat(finished.reason()).isEqualTo("tablebase: KQvK, win for white");
			})
			.verifyComplete();
		assertThat(white.last()).isInstanceOf(End.class);
		assertThat(white.sentFromVirtualThread.getLast()).isTrue();
		assertThat(white.sentFromVirtualThread.getFirst()).isFalse();
	}

	private void bothReady() {
		white.client(new Ready(GAME, Color.WHITE));
		black.client(new Ready(GAME, Color.BLACK));
	}
}
