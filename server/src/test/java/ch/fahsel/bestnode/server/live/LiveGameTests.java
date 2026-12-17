package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.Analysis;
import ch.fahsel.bestnode.server.game.AnalysisLine;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameFixtures;
import ch.fahsel.bestnode.server.game.GameHeader;
import ch.fahsel.bestnode.server.game.PlayedMove;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

class LiveGameTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000004");

	private final GameHeader header = GameFixtures.header(GAME, Instant.parse("2026-12-12T10:00:00Z"));

	private final LiveGame game = new LiveGame(header, 256);

	@Test
	void aSpectatorGetsASnapshotOfEverythingSoFarAndThenTheEventsInOrder() {
		game.apply(new GameEvent.GameStarted(GAME, header));
		game.apply(new GameEvent.PlayStarted(GAME, Instant.parse("2026-12-12T10:00:01Z")));
		game.apply(move(1, Color.WHITE, "e2e4", "e4"));
		game.apply(info(1, Color.BLACK, "e7e5", "e5"));

		StepVerifier.create(game.events())
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.SNAPSHOT);
				var view = (GameView) event.data();
				assertThat(view.status()).isEqualTo(GameStatus.RUNNING);
				assertThat(view.moves()).extracting(MoveView::san).containsExactly("e4");
				assertThat(view.moves().getFirst().fen()).isNull();
				assertThat(view.clocks().running()).isEqualTo(Color.BLACK);
				assertThat(view.clocks().whiteMs()).isEqualTo(59_000);
				assertThat(view.analysis().lines().getFirst().san()).containsExactly("e5");
			})
			.then(() -> game.apply(move(2, Color.BLACK, "e7e5", "e5")))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.MOVE);
				assertThat(((MoveView) event.data()).fen()).isEqualTo("fen-2");
			})
			.assertNext(event -> assertThat(((Clocks) event.data()).running()).isEqualTo(Color.WHITE))
			.then(() -> game.apply(info(2, Color.WHITE, "g1f3", "Nf3")))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.PV))
			.then(() -> game.apply(ended()))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.GAME_ENDED);
				assertThat(((GameEnd) event.data()).result()).isEqualTo(Result.WHITE_WINS);
			})
			.verifyComplete();
	}

	@Test
	void theHeaderLearnsWhenTheFirstClockStarted() {
		Instant at = Instant.parse("2026-12-12T10:00:20Z");
		game.apply(new GameEvent.GameStarted(GAME, header));

		StepVerifier.create(game.events())
			.assertNext(event -> assertThat(((GameView) event.data()).header().playStartedAt()).isNull())
			.then(() -> game.apply(new GameEvent.PlayStarted(GAME, at)))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.PLAY_STARTED);
				assertThat(event.data()).isEqualTo(new LiveGame.PlayStartedView(at));
			})
			.thenCancel()
			.verify();
		assertThat(game.view().header().playStartedAt()).isEqualTo(at);
		assertThat(game.entry().header().playStartedAt()).isEqualTo(at);
	}

	@Test
	void noClockRunsWhileTheGameWaitsForItsEnginesAndFollowersNorForBookMoves() {
		game.apply(new GameEvent.GameStarted(GAME, header));
		game.apply(new GameEvent.MoveMade(GAME, 1, Color.WHITE, new PlayedMove("e2e4", "e4", 60_000, 0, 0, null, 0, 0, true), "fen-1", 60_000,
				60_000));

		StepVerifier.create(game.events())
			.assertNext(event -> assertThat(((GameView) event.data()).clocks().running()).isNull())
			.then(() -> game.apply(new GameEvent.PlayStarted(GAME, Instant.parse("2026-12-12T10:00:20Z"))))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.PLAY_STARTED))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.CLOCKS);
				var clocks = (Clocks) event.data();
				assertThat(clocks.running()).isEqualTo(Color.BLACK);
				assertThat(clocks.whiteMs()).isEqualTo(60_000);
				assertThat(clocks.blackMs()).isEqualTo(60_000);
			})
			.thenCancel()
			.verify();
		assertThat(game.entry().toMove()).isEqualTo(Color.BLACK);
	}

	@Test
	void eventIdsIncreaseFromTheSnapshotOn() {
		game.apply(move(1, Color.WHITE, "e2e4", "e4"));

		StepVerifier.create(game.events().map(LiveEvent::id))
			.expectNext(2L)
			.then(() -> game.apply(move(2, Color.BLACK, "e7e5", "e5")))
			.expectNext(3L, 4L)
			.thenCancel()
			.verify();
	}

	@Test
	void aFinishedGameSendsItsSnapshotAndEnds() {
		game.apply(move(1, Color.WHITE, "e2e4", "e4"));
		game.apply(ended());

		StepVerifier.create(game.events())
			.assertNext(event -> {
				var view = (GameView) event.data();
				assertThat(view.status()).isEqualTo(GameStatus.FINISHED);
				assertThat(view.end().termination()).isEqualTo(Termination.NORMAL);
				assertThat(view.clocks().running()).isNull();
			})
			.verifyComplete();
	}

	@Test
	void aSlowSpectatorGetsEveryMoveButOnlyTheNewestAnalysis() {
		StepVerifier.create(game.events(), 1)
			.expectNextMatches(event -> event.type().equals(LiveEvent.SNAPSHOT))
			.then(() -> {
				for (int i = 0; i < 20; i++) {
					game.apply(info(0, Color.WHITE, "e2e4", "e4"));
				}
				game.apply(move(1, Color.WHITE, "e2e4", "e4"));
				for (int i = 0; i < 20; i++) {
					game.apply(info(1, Color.BLACK, "e7e5", "e5"));
				}
				game.apply(move(2, Color.BLACK, "e7e5", "e5"));
				game.apply(info(2, Color.WHITE, "g1f3", "Nf3"));
				game.apply(ended());
			})
			.thenRequest(Long.MAX_VALUE)
			.recordWith(java.util.ArrayList::new)
			.thenConsumeWhile(event -> true)
			.consumeRecordedWith(events -> {
				assertThat(events).filteredOn(event -> !event.type().equals(LiveEvent.PV))
					.extracting(LiveEvent::type)
					.containsExactly(LiveEvent.MOVE, LiveEvent.CLOCKS, LiveEvent.MOVE, LiveEvent.CLOCKS,
							LiveEvent.GAME_ENDED);
				assertThat(events).filteredOn(event -> event.type().equals(LiveEvent.PV))
					.hasSizeLessThanOrEqualTo(2)
					.last()
					.extracting(event -> ((Analysis) event.data()).ply())
					.isEqualTo(2);
			})
			.verifyComplete();
	}

	@Test
	void aSpectatorThatFallsTooFarBehindIsLetGo() {
		var small = new LiveGame(header, 2);

		StepVerifier.create(small.events(), 1)
			.expectNextMatches(event -> event.type().equals(LiveEvent.SNAPSHOT))
			.then(() -> {
				for (int ply = 1; ply <= 10; ply++) {
					small.apply(move(ply, ply % 2 == 1 ? Color.WHITE : Color.BLACK, "e2e4", "e4"));
				}
			})
			.thenRequest(Long.MAX_VALUE)
			.recordWith(java.util.ArrayList::new)
			.thenConsumeWhile(event -> true)
			.consumeRecordedWith(events -> assertThat(events).as("the buffered events, not all 20").hasSizeLessThan(20))
			.verifyComplete();
		// The game goes on for everyone else.
		small.apply(move(11, Color.WHITE, "b8c6", "Nc6"));
		assertThat(small.view().moves()).hasSize(11);
	}

	@Test
	void aSpectatorThatLeavesIsForgotten() {
		StepVerifier.create(game.events()).expectNextCount(1).thenCancel().verify();

		game.apply(move(1, Color.WHITE, "e2e4", "e4"));

		assertThat(game.view().moves()).hasSize(1);
	}

	@Test
	void theSideToMoveComesFromTheFen() {
		assertThat(LiveGame.sideToMove("8/8/8/8/8/8/8/K6k b - - 0 1")).isEqualTo(Color.BLACK);
		assertThat(LiveGame.sideToMove("8/8/8/8/8/8/8/K6k w - - 0 1")).isEqualTo(Color.WHITE);
	}

	@Test
	void streamsPonderAnalysisAndForgetsItWithTheNextMove() {
		game.apply(move(1, Color.WHITE, "e2e4", "e4"));
		var line = new AnalysisLine(1, 10, null, null, null, null, null, List.of("g1f3"), List.of("Nf3"));
		var ponder = new GameEvent.PonderReceived(GAME, Color.WHITE, "e7e5", "e5",
				new Analysis(2, Color.WHITE, List.of(line)));

		StepVerifier.create(game.events())
			.assertNext(event -> assertThat(((GameView) event.data()).ponder()).isNull())
			.then(() -> game.apply(ponder))
			.assertNext(event -> {
				assertThat(event.type()).isEqualTo(LiveEvent.PONDER);
				assertThat(((PonderView) event.data()).san()).isEqualTo("e5");
			})
			.then(() -> assertThat(game.view().ponder().analysis().best().san()).containsExactly("Nf3"))
			.then(() -> game.apply(move(2, Color.BLACK, "c7c5", "c5")))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.MOVE))
			.assertNext(event -> assertThat(event.type()).isEqualTo(LiveEvent.CLOCKS))
			.then(() -> assertThat(game.view().ponder()).isNull())
			.thenCancel()
			.verify();
	}

	static GameEvent.MoveMade move(int ply, Color color, String uci, String san) {
		return new GameEvent.MoveMade(GAME, ply, color, new PlayedMove(uci, san, 59_000, 1_000, 0, null), "fen-" + ply,
				color == Color.WHITE ? 59_000 : 60_000, color == Color.WHITE ? 60_000 : 59_000);
	}

	static GameEvent.InfoReceived info(int ply, Color color, String uci, String san) {
		return info(GAME, ply, color, uci, san);
	}

	static GameEvent.InfoReceived info(UUID game, int ply, Color color, String uci, String san) {
		var line = new AnalysisLine(1, 10, null, null, null, null, null, List.of(uci), List.of(san));
		return new GameEvent.InfoReceived(game, null, new Analysis(ply, color, List.of(line)));
	}

	static GameEvent.GameEnded ended() {
		return new GameEvent.GameEnded(GAME, Result.WHITE_WINS, Termination.NORMAL, "checkmate", 50_000, 40_000);
	}
}
