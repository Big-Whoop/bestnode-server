package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Assign;
import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Go;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The arbiter plays an opening's book moves before the engines move (F19). */
class ArbiterBookTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000019");

	private static final ArbiterProperties.Tolerance NO_TOLERANCE = new ArbiterProperties.Tolerance(0, 40, 0, 0);

	private static final Opening SICILIAN = new Opening("Book", 7, "Sicilian", List.of("e2e4", "c7c5", "g1f3"));

	@Test
	void playsTheBookMovesWithoutClocksAndSendsThemInGo() {
		Arbiter arbiter = arbiter(setup(SICILIAN, null));

		Step start = arbiter.on(new Input.Start(), 0);

		assertThat(start.events()).filteredOn(GameEvent.MoveMade.class::isInstance)
			.map(GameEvent.MoveMade.class::cast)
			.satisfiesExactly(e4 -> {
				assertThat(e4.move()).isEqualTo(PlayedMove.book("e2e4", "e4", 60_000));
				assertThat(e4.ply()).isEqualTo(1);
				assertThat(e4.whiteMs()).isEqualTo(60_000);
			}, c5 -> assertThat(c5.move().san()).isEqualTo("c5"), nf3 -> {
				assertThat(nf3.move().san()).isEqualTo("Nf3");
				assertThat(nf3.color()).isEqualTo(Color.WHITE);
				assertThat(nf3.fen()).startsWith("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b");
			});
		// the engines start from the start position and get the book moves as the game's moves
		assertThat((Assign) start.messages().getFirst().message())
			.satisfies(assign -> assertThat(assign.startFen()).isEqualTo(Notation.START_FEN));
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), 0);
		Step go = arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), 0);
		assertThat(go.messages()).singleElement()
			.satisfies(outgoing -> assertThat(outgoing.message())
				.isEqualTo(new Go(GAME, Color.BLACK, List.of("e2e4", "c7c5", "g1f3"), 60_000, 60_000, 1_000, 1_000)));

		arbiter.on(new Input.GoSent(), 0);
		Step moved = arbiter.on(new Input.FromSeat(Color.BLACK, new BestMove(GAME, Color.BLACK, "d7d6", 10)), 10);
		assertThat(moved.events()).filteredOn(GameEvent.MoveMade.class::isInstance)
			.map(GameEvent.MoveMade.class::cast)
			.singleElement()
			.satisfies(d6 -> {
				assertThat(d6.ply()).isEqualTo(4);
				assertThat(d6.move().book()).isFalse();
				assertThat(d6.blackMs()).isEqualTo(60_990);
			});
	}

	@Test
	void aReplacementGameKeepsItsOpeningButDoesNotPlayItAgain() {
		String afterBook = "rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2";
		GameSetup replacement = setup(SICILIAN, afterBook, UUID.randomUUID());
		assertThat(replacement.bookMoves()).isEmpty();
		assertThat(replacement.opening()).isEqualTo(SICILIAN);

		Step start = arbiter(replacement).on(new Input.Start(), 0);

		assertThat(start.events()).noneMatch(GameEvent.MoveMade.class::isInstance);
	}

	@Test
	void stopsTheBookAtAMoveThatIsNotLegal() {
		Arbiter arbiter = arbiter(setup(new Opening("Book", 1, null, List.of("e2e4", "e2e4")), null));

		Step start = arbiter.on(new Input.Start(), 0);

		assertThat(start.events()).filteredOn(GameEvent.MoveMade.class::isInstance).hasSize(1);
	}

	private static GameSetup setup(Opening opening, String fen) {
		return setup(opening, fen, null);
	}

	private static GameSetup setup(Opening opening, String fen, UUID continues) {
		return new GameSetup(GAME, UUID.randomUUID(), "Cup", "1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), fen == null ? Notation.START_FEN : fen,
				new TimeControl(60_000, 1_000), 1, false, null, null, continues, Variant.STANDARD, null, opening);
	}

	private static Arbiter arbiter(GameSetup setup) {
		return new Arbiter(setup, new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30), NO_TOLERANCE),
				color -> 0L, Instant.now());
	}
}
