package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import java.util.List;
import java.util.UUID;

/**
 * What a game is, before it is played.
 *
 * @param id the game
 * @param tournamentId the tournament the game belongs to, or {@code null}
 * @param event the PGN {@code Event}: the tournament's name, or {@code null} for a game of its own
 * @param round the PGN {@code Round}, such as {@code 3.2.1}
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 * @param multiPv the number of lines each engine searches and that are kept, 1 to 8
 * @param ponder whether the engines ponder
 * @param whiteStartMs white's clock at the start when it is not {@code timeControl.initialMs}, as in a replacement
 *        game (F06), else {@code null}
 * @param blackStartMs black's clock at the start likewise, else {@code null}
 * @param continues the interrupted part this replacement game continues, else {@code null}
 * @param variant the rules the game is played under (F14); {@code null} reads as standard
 * @param adjudication the adjudication rules (F15); {@code null} reads as none
 * @param opening the opening from a book (F19), or {@code null}; its moves are played at the start unless the game
 *        continues an interrupted part, which played them already
 */
public record GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
		String startFen, TimeControl timeControl, int multiPv, boolean ponder, Long whiteStartMs, Long blackStartMs,
		UUID continues, Variant variant, Adjudication adjudication, Opening opening) {

	/** The most lines of analysis a game can have: the size of the UI's arrow palette. */
	public static final int MAX_MULTI_PV = 8;

	public GameSetup {
		variant = Variant.orStandard(variant);
		adjudication = Adjudication.orNone(adjudication);
		if (multiPv < 1 || multiPv > MAX_MULTI_PV) {
			throw new IllegalArgumentException("multiPv must be between 1 and " + MAX_MULTI_PV + ": " + multiPv);
		}
	}

	/** A game without an opening from a book, as every game before F19. */
	public GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
			String startFen, TimeControl timeControl, int multiPv, boolean ponder, Long whiteStartMs, Long blackStartMs,
			UUID continues, Variant variant, Adjudication adjudication) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, multiPv, ponder, whiteStartMs,
				blackStartMs, continues, variant, adjudication, null);
	}

	/** The book moves the arbiter plays before the engines move: none in a replacement game (F19). */
	public List<String> bookMoves() {
		return opening == null || continues != null ? List.of() : opening.moves();
	}

	/** A game that starts with both clocks at the time control's initial time. */
	public GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
			String startFen, TimeControl timeControl, int multiPv, boolean ponder) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, multiPv, ponder, null, null, null,
				Variant.STANDARD);
	}

	/** A game without adjudication, as every game before F15. */
	public GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
			String startFen, TimeControl timeControl, int multiPv, boolean ponder, Long whiteStartMs, Long blackStartMs,
			UUID continues, Variant variant) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, multiPv, ponder, whiteStartMs,
				blackStartMs, continues, variant, Adjudication.NONE);
	}

	/** A standard game, as every game before F14. */
	public GameSetup(UUID id, UUID tournamentId, String event, String round, Player white, Player black,
			String startFen, TimeControl timeControl, int multiPv, boolean ponder, Long whiteStartMs, Long blackStartMs,
			UUID continues) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, multiPv, ponder, whiteStartMs,
				blackStartMs, continues, Variant.STANDARD);
	}

	/** A game outside a tournament, numbered {@code round}, with one line and without pondering. */
	public GameSetup(UUID id, int round, Player white, Player black, String startFen, TimeControl timeControl) {
		this(id, null, null, Integer.toString(round), white, black, startFen, timeControl, 1, false);
	}

	/** The clock {@code color} starts with. */
	public long startMs(Color color) {
		Long start = color == Color.WHITE ? whiteStartMs : blackStartMs;
		return start == null ? timeControl.initialMs() : start;
	}

	/** The engine playing {@code color}. */
	public Player player(Color color) {
		return color == Color.WHITE ? white : black;
	}
}
