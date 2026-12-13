package ch.fahsel.bestnode.protocol;

import java.util.regex.Pattern;

/**
 * Syntax checks for what travels as text: moves in UCI notation and FEN. They check the form only, not
 * whether a move is legal; legality is the server's job.
 */
public final class Notation {

	private static final Pattern UCI_MOVE = Pattern.compile("[a-h][1-8][a-h][1-8][qrbn]?");

	private static final Pattern FEN = Pattern.compile(
			"(?<board>[pnbrqkPNBRQK1-8]+(?:/[pnbrqkPNBRQK1-8]+){7}) [wb] (?:-|K?Q?k?q?) (?:-|[a-h][36]) \\d+ [1-9]\\d*");

	/**
	 * A FEN of a Chess960 game: castling rights as X-FEN ({@code KQkq} for the outermost rooks, a file letter for
	 * another) or Shredder-FEN (file letters only), at most two per side.
	 */
	private static final Pattern FEN_960 = Pattern.compile(
			"(?<board>[pnbrqkPNBRQK1-8]+(?:/[pnbrqkPNBRQK1-8]+){7}) [wb] (?:-|(?=[KQA-Hkqa-h])[KQA-H]{0,2}[kqa-h]{0,2})"
					+ " (?:-|[a-h][36]) \\d+ [1-9]\\d*");

	private static final Pattern RANK_SPLIT = Pattern.compile("/");

	/** The standard start position. */
	public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

	private Notation() {
	}

	/**
	 * Whether {@code move} is a move in UCI notation, such as {@code e2e4} or {@code e7e8q}.
	 *
	 * @param move the text to check, may be {@code null}
	 * @return whether it has the form of a UCI move
	 */
	public static boolean isUciMove(String move) {
		return move != null && UCI_MOVE.matcher(move).matches();
	}

	/**
	 * Whether {@code fen} is a syntactically valid FEN: eight ranks of eight squares, side to move, castling,
	 * en passant square and both counters.
	 *
	 * @param fen the text to check, may be {@code null}
	 * @return whether it has the form of a FEN
	 */
	public static boolean isFen(String fen) {
		return isFen(fen, Variant.STANDARD);
	}

	/**
	 * Whether {@code fen} is a syntactically valid FEN for a game of {@code variant}: in Chess960 the castling
	 * rights may also name the rooks' files (since 0.8).
	 *
	 * @param fen the text to check, may be {@code null}
	 * @param variant the rules of the game; {@code null} means standard
	 * @return whether it has the form of a FEN
	 */
	public static boolean isFen(String fen, Variant variant) {
		if (fen == null) {
			return false;
		}
		var matcher = (Variant.orStandard(variant) == Variant.CHESS960 ? FEN_960 : FEN).matcher(fen);
		if (!matcher.matches()) {
			return false;
		}
		for (String rank : RANK_SPLIT.split(matcher.group("board"))) {
			int squares = 0;
			for (char c : rank.toCharArray()) {
				squares += Character.isDigit(c) ? c - '0' : 1;
			}
			if (squares != 8) {
				return false;
			}
		}
		return true;
	}
}
