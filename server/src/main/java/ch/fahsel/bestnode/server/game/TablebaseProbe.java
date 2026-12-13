package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.server.tablebase.Wdl;
import java.util.Optional;

/**
 * The endgame tables an arbiter asks for the tablebase rule (F16). A probe reads files and may wait for the disk, so
 * a game whose rules include tablebases feeds its arbiter the engines' moves on a virtual thread ({@link GameRunner}).
 */
public interface TablebaseProbe {

	/** No tables: the rule never ends a game. */
	TablebaseProbe NONE = new TablebaseProbe() {

		@Override
		public int pieces() {
			return 0;
		}

		@Override
		public Optional<Wdl> probe(String fen) {
			return Optional.empty();
		}
	};

	/** The most pieces of a position the tables hold: 0 without tables. */
	int pieces();

	/** The tables' value of the position for the side to move, or empty when they have none for it. */
	Optional<Wdl> probe(String fen);
}
