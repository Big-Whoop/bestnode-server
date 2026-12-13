package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The arbiter applies the adjudication rules of F15 after every move. */
class ArbiterAdjudicationTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000015");

	private static final Adjudication.DrawRule DRAW = new Adjudication.DrawRule(1, 2, 20, false);

	private long now;

	private Arbiter arbiter;

	private int ply;

	@Test
	void theDrawRuleEndsTheGameWithTerminationAdjudication() {
		start(Notation.START_FEN, Variant.STANDARD, new Adjudication(DRAW, null, null));

		play(Color.WHITE, "g1f3", 10);
		play(Color.BLACK, "g8f6", -15);
		play(Color.WHITE, "b1c3", 20);
		Step last = play(Color.BLACK, "b8c6", 0);

		assertThat(last.finished().result()).isEqualTo(Result.DRAW);
		assertThat(last.finished().termination()).isEqualTo(Termination.ADJUDICATION);
		assertThat(last.finished().reason()).isEqualTo("draw rule: both engines within ±0.20 for 2 moves");
		assertThat(last.messages()).extracting(outgoing -> ((End) outgoing.message()).termination())
			.containsOnly(Termination.ADJUDICATION);
	}

	@Test
	void aMoveWithoutAScoreKeepsTheDrawRuleFromEndingTheGame() {
		start(Notation.START_FEN, Variant.STANDARD, new Adjudication(DRAW, null, null));

		play(Color.WHITE, "g1f3", 10);
		play(Color.BLACK, "g8f6", null);
		play(Color.WHITE, "b1c3", 20);
		assertThat(play(Color.BLACK, "b8c6", 0).finished()).isNull();
		assertThat(play(Color.WHITE, "f3g1", 0).finished()).isNull();
		assertThat(play(Color.BLACK, "f6g8", 0).finished().termination()).isEqualTo(Termination.ADJUDICATION);
	}

	@Test
	void theWinRuleWaitsForTheWinnerWhenBothMustAgree() {
		start(Notation.START_FEN, Variant.STANDARD,
				new Adjudication(null, new Adjudication.WinRule(2, 600, true), null));

		play(Color.WHITE, "g1f3", 100);
		play(Color.BLACK, "g8f6", -700);
		play(Color.WHITE, "b1c3", 650);
		assertThat(play(Color.BLACK, "b8c6", -800).finished()).isNull();
		Step last = play(Color.WHITE, "f3g1", 900);

		assertThat(last.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(last.finished().reason())
			.isEqualTo("win rule: black's engine at −6.00 or worse for 2 moves, white's at +6.00 or better");
	}

	@Test
	void theRulesOfChessComeFirst() {
		// the move limit holds after Black's second move, the very move that mates
		start(Notation.START_FEN, Variant.STANDARD, new Adjudication(null, null, 2));

		play(Color.WHITE, "f2f3", 0);
		play(Color.BLACK, "e7e5", 0);
		play(Color.WHITE, "g2g4", 0);
		Step mate = play(Color.BLACK, "d8h4", null);

		assertThat(mate.finished().termination()).isEqualTo(Termination.NORMAL);
		assertThat(mate.finished().reason()).isEqualTo("checkmate");
	}

	@Test
	void theMoveLimitCountsTheMoveNumbersOfTheStartPosition() {
		start("4k3/8/8/8/8/8/8/R3K3 w - - 0 30", Variant.STANDARD, new Adjudication(null, null, 31));

		assertThat(play(Color.WHITE, "a1a2", null).finished()).isNull();
		assertThat(play(Color.BLACK, "e8d8", null).finished()).isNull();
		assertThat(play(Color.WHITE, "a2a1", null).finished()).isNull();
		Step last = play(Color.BLACK, "d8e8", null);

		assertThat(last.finished().result()).isEqualTo(Result.DRAW);
		assertThat(last.finished().reason()).isEqualTo("move limit: 31 moves");
	}

	@Test
	void aChess960CastleIsQuietForTheDrawRule() {
		// #105 QNRBBNKR: white castles short with the king on g1 already, written g1h1 (king onto its rook)
		start(Chess960.startFen(105), Variant.CHESS960,
				new Adjudication(new Adjudication.DrawRule(1, 2, 20, true), null, null));

		play(Color.WHITE, "f1g3", 0);
		play(Color.BLACK, "f8g6", 0);
		play(Color.WHITE, "g1h1", 0);
		Step last = play(Color.BLACK, "b8c6", 0);

		assertThat(last.finished().termination()).isEqualTo(Termination.ADJUDICATION);
		assertThat(last.finished().reason()).endsWith(", without captures or pawn moves");
	}

	@Test
	void aPawnMoveBreaksAQuietRunInChess960() {
		start(Chess960.startFen(105), Variant.CHESS960,
				new Adjudication(new Adjudication.DrawRule(1, 2, 20, true), null, null));

		play(Color.WHITE, "f1g3", 0);
		play(Color.BLACK, "f8g6", 0);
		play(Color.WHITE, "g1h1", 0);

		assertThat(play(Color.BLACK, "e7e6", 0).finished()).isNull();
	}

	@Test
	void aGameWithoutRulesIsNotAdjudicated() {
		start(Notation.START_FEN, Variant.STANDARD, Adjudication.NONE);

		play(Color.WHITE, "g1f3", 0);
		play(Color.BLACK, "g8f6", 0);
		play(Color.WHITE, "f3g1", 0);
		assertThat(play(Color.BLACK, "f6g8", 0).finished()).isNull();
	}

	@Test
	void theDrawRuleCountsOnlyEngineMovesAfterABook() {
		// book moves have no score: the run starts with the engines' moves (F19)
		startFromBook(new Adjudication(DRAW, null, null), List.of("e2e4", "e7e5", "g1f3", "b8c6"));

		play(Color.WHITE, "f1c4", 10);
		assertThat(play(Color.BLACK, "g8f6", -15).finished()).isNull();
		play(Color.WHITE, "d2d3", 20);
		assertThat(play(Color.BLACK, "f8c5", 0).finished().termination()).isEqualTo(Termination.ADJUDICATION);
	}

	@Test
	void theMoveLimitCountsTheBookMoves() {
		startFromBook(new Adjudication(null, null, 3), List.of("e2e4", "e7e5", "g1f3", "b8c6"));

		play(Color.WHITE, "f1c4", 0);
		Step last = play(Color.BLACK, "g8f6", 0);

		assertThat(last.finished().termination()).isEqualTo(Termination.ADJUDICATION);
		assertThat(last.finished().result()).isEqualTo(Result.DRAW);
	}

	private void startFromBook(Adjudication rules, List<String> book) {
		start(Notation.START_FEN, Variant.STANDARD, rules, new Opening("Book", 1, null, book));
		ply = book.size();
	}

	private void start(String fen, Variant variant, Adjudication rules) {
		start(fen, variant, rules, null);
	}

	private void start(String fen, Variant variant, Adjudication rules, Opening opening) {
		var setup = new GameSetup(GAME, UUID.randomUUID(), "Cup", "1.1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), fen, new TimeControl(600_000, 0), 1, false, null, null,
				null, variant, rules, opening);
		arbiter = new Arbiter(setup,
				new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30),
						new ArbiterProperties.Tolerance(0, 40, 0, 0)),
				color -> 0L, Instant.now());
		arbiter.on(new Input.Start(), now);
		arbiter.on(new Input.FromSeat(Color.WHITE, new Ready(GAME, Color.WHITE)), now);
		arbiter.on(new Input.FromSeat(Color.BLACK, new Ready(GAME, Color.BLACK)), now);
	}

	/** Plays {@code uci} after an info line with the mover's score {@code cp}, none for {@code null}. */
	private Step play(Color color, String uci, Integer cp) {
		arbiter.on(new Input.GoSent(), now);
		now += 10;
		arbiter.on(new Input.FromSeat(color, new Info(GAME, color, ply, 1, 10, null,
				cp == null ? null : new Score(cp, null, null), null, null, null, List.of(uci))), now);
		ply++;
		return arbiter.on(new Input.FromSeat(color, new BestMove(GAME, color, uci, 10)), now);
	}
}
