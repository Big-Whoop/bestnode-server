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
		if (fen == null) {
			return false;
		}
		var matcher = FEN.matcher(fen);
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
