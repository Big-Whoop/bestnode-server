package ch.fahsel.bestnode.server.game;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.BestMove;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Info;
import ch.fahsel.bestnode.protocol.Ready;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Arbiter.Input;
import ch.fahsel.bestnode.server.game.Arbiter.Step;
import ch.fahsel.bestnode.server.tablebase.SyzygyTablebase;
import ch.fahsel.bestnode.server.tablebase.TestTables;
import ch.fahsel.bestnode.server.tablebase.Wdl;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The arbiter applies the tablebase rule of F16 after every move, after the rules of chess and before F15's. */
class ArbiterTablebaseTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000016");

	private static final Adjudication.TablebaseRule ALL = new Adjudication.TablebaseRule(7, Adjudication.Results.ALL,
			false);

	private long now;

	private Arbiter arbiter;

	private int ply;

	@Test
	void aWonPositionAfterACaptureEndsTheGame() {
		start("4k3/8/8/8/8/8/3r4/3QK3 w - - 5 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), tables());

		Step last = play(Color.WHITE, "d1d2", null);

		assertThat(last.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(last.finished().termination()).isEqualTo(Termination.ADJUDICATION);
		assertThat(last.finished().reason()).isEqualTo("tablebase: KQvK, win for white");
	}

	@Test
	void aWinWithARunningCounterWaitsUnlessThe50MoveRuleIsIgnored() {
		start("4k3/8/8/8/8/8/8/3QK3 w - - 0 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), tables());
		assertThat(play(Color.WHITE, "d1d2", null).finished()).isNull();

		start("4k3/8/8/8/8/8/8/3QK3 w - - 0 1", Variant.STANDARD,
				new Adjudication(null, null, null, new Adjudication.TablebaseRule(7, Adjudication.Results.ALL, true)),
				tables());
		Step last = play(Color.WHITE, "d1d2", null);
		assertThat(last.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(last.finished().reason()).isEqualTo("tablebase: KQvK, win for white");
	}

	@Test
	void aDrawnPositionEndsTheGameAtAnyCounter() {
		start("8/8/3k4/8/8/3K4/r7/7R w - - 3 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), tables());

		Step last = play(Color.WHITE, "h1g1", null);

		assertThat(last.finished().result()).isEqualTo(Result.DRAW);
		assertThat(last.finished().reason()).isEqualTo("tablebase: KRvKR, draw");
	}

	@Test
	void aLostPositionWithARunningCounterPlaysOn() {
		// after Rh2 Black takes on a2; the counter is at 4, so the 50-move rule might still save White
		start("8/8/3k4/8/8/3K4/r7/7R w - - 3 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), tables());

		assertThat(play(Color.WHITE, "h1h2", null).finished()).isNull();
	}

	@Test
	void decisiveLetsDrawsPlayOnAndDrawsLetsWinsPlayOn() {
		start("8/8/3k4/8/8/3K4/r7/7R w - - 3 1", Variant.STANDARD, new Adjudication(null, null, null,
				new Adjudication.TablebaseRule(7, Adjudication.Results.DECISIVE, false)), tables());
		assertThat(play(Color.WHITE, "h1g1", null).finished()).isNull();

		start("4k3/8/8/8/8/8/3r4/3QK3 w - - 5 1", Variant.STANDARD, new Adjudication(null, null, null,
				new Adjudication.TablebaseRule(7, Adjudication.Results.DRAWS, false)), tables());
		assertThat(play(Color.WHITE, "d1d2", null).finished()).isNull();
	}

	@Test
	void aPositionWithCastlingRightsIsNotProbed() {
		var fake = new FakeTables(Wdl.LOSS);
		start("4k3/8/8/8/8/8/8/R3K3 b Q - 0 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), fake);

		assertThat(play(Color.BLACK, "e8d7", null).finished()).isNull();
		assertThat(fake.probed).isEmpty();
		Step last = play(Color.WHITE, "a1a2", null);
		assertThat(fake.probed).containsExactly("8/3k4/8/8/8/8/R7/4K3 b - - 2 2");
		assertThat(last.finished()).isNull();
	}

	@Test
	void aChess960PositionWithCastlingRightsIsNotProbed() {
		var fake = new FakeTables(Wdl.DRAW);
		start("4k3/8/8/8/8/8/8/R3K3 b A - 0 1", Variant.CHESS960, new Adjudication(null, null, null, ALL), fake);

		assertThat(play(Color.BLACK, "e8d7", null).finished()).isNull();
		assertThat(fake.probed).isEmpty();
		assertThat(play(Color.WHITE, "e1d1", null).finished().reason()).isEqualTo("tablebase: KRvK, draw");
	}

	@Test
	void aPositionWithMorePiecesThanTheRuleAllowsIsNotProbed() {
		var fake = new FakeTables(Wdl.DRAW);
		start("4k3/8/8/8/8/8/8/R2QK3 w - - 0 1", Variant.STANDARD,
				new Adjudication(null, null, null, new Adjudication.TablebaseRule(3, Adjudication.Results.ALL, false)),
				fake);

		assertThat(play(Color.WHITE, "a1a2", null).finished()).isNull();
		assertThat(fake.probed).isEmpty();
	}

	@Test
	void mateComesBeforeTheTables() {
		var fake = new FakeTables(Wdl.DRAW);
		start("k7/8/1K6/8/8/8/8/2Q5 w - - 0 1", Variant.STANDARD, new Adjudication(null, null, null, ALL), fake);

		Step mate = play(Color.WHITE, "c1c8", null);

		assertThat(mate.finished().termination()).isEqualTo(Termination.NORMAL);
		assertThat(mate.finished().reason()).isEqualTo("checkmate");
	}

	@Test
	void theTablesComeBeforeTheDrawRule() {
		// no value after White's move, a draw after Black's, when the draw rule holds as well
		var fake = new FakeTables(null, Wdl.DRAW);
		start("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", Variant.STANDARD,
				new Adjudication(new Adjudication.DrawRule(1, 1, 20, false), null, null, ALL), fake);

		play(Color.WHITE, "a1a2", 0);
		Step last = play(Color.BLACK, "e8d8", 0);

		assertThat(last.finished().reason()).isEqualTo("tablebase: KRvK, draw");
	}

	@Test
	void aCursedWinIsADrawUnlessThe50MoveRuleIsIgnored() {
		start("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", Variant.STANDARD, new Adjudication(null, null, null, ALL),
				new FakeTables(Wdl.BLESSED_LOSS));
		Step drawn = play(Color.WHITE, "a1a2", null);
		assertThat(drawn.finished().result()).isEqualTo(Result.DRAW);
		assertThat(drawn.finished().reason()).isEqualTo("tablebase: KRvK, draw, cursed win for white");

		start("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", Variant.STANDARD,
				new Adjudication(null, null, null, new Adjudication.TablebaseRule(7, Adjudication.Results.ALL, true)),
				new FakeTables(Wdl.BLESSED_LOSS));
		Step won = play(Color.WHITE, "a1a2", null);
		assertThat(won.finished().result()).isEqualTo(Result.WHITE_WINS);
		assertThat(won.finished().reason()).isEqualTo("tablebase: KRvK, win for white, 50-move rule ignored");
	}

	@Test
	void aGameWithoutTheRuleDoesNotAskTheTables() {
		var fake = new FakeTables(Wdl.DRAW);
		start("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", Variant.STANDARD, Adjudication.NONE, fake);

		assertThat(play(Color.WHITE, "a1a2", null).finished()).isNull();
		assertThat(fake.probed).isEmpty();
	}

	/** The small tables of the test resources: the 3-piece set and some 4-piece tables. */
	static TablebaseProbe tables() {
		SyzygyTablebase tables = TestTables.all();
		return new TablebaseProbe() {

			@Override
			public int pieces() {
				return tables.pieces();
			}

			@Override
			public Optional<Wdl> probe(String fen) {
				return tables.probe(fen);
			}
		};
	}

	/** Tables that give every position the same value and remember what they were asked. */
	private static final class FakeTables implements TablebaseProbe {

		final List<Wdl> values;

		final List<String> probed = new ArrayList<>();

		/** Gives the values in turn, the last one from then on; {@code null} for none. */
		FakeTables(Wdl... values) {
			this.values = Arrays.asList(values);
		}

		@Override
		public int pieces() {
			return 7;
		}

		@Override
		public Optional<Wdl> probe(String fen) {
			probed.add(fen);
			return Optional.ofNullable(values.get(Math.min(probed.size(), values.size()) - 1));
		}
	}

	private void start(String fen, Variant variant, Adjudication rules, TablebaseProbe tablebase) {
		now = 0;
		ply = 0;
		var setup = new GameSetup(GAME, UUID.randomUUID(), "Cup", "1.1.1", new TestPlayer("white-client", "white-engine"),
				new TestPlayer("black-client", "black-engine"), fen, new TimeControl(600_000, 0), 1, false, null, null,
				null, variant, rules, null);
		arbiter = new Arbiter(setup,
				new ArbiterProperties(Duration.ofSeconds(1), Duration.ofSeconds(30),
						new ArbiterProperties.Tolerance(0, 40, 0, 0)),
				color -> 0L, Instant.now(), false, tablebase);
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
