package ch.fahsel.bestnode.server.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The 960 start positions of Chess960 by number, 0 to 959, in the standard numbering (Scharnagl): number 518 is
 * the standard position {@code RNBQKBNR} (F14).
 */
public final class Chess960 {

	/** How many start positions there are. */
	public static final int POSITIONS = 960;

	/** The number of the standard position. */
	public static final int STANDARD = 518;

	/** The two knights' squares among the five free ones, by the knights' digit of the number. */
	private static final int[][] KNIGHTS = { { 0, 1 }, { 0, 2 }, { 0, 3 }, { 0, 4 }, { 1, 2 }, { 1, 3 }, { 1, 4 },
			{ 2, 3 }, { 2, 4 }, { 3, 4 } };

	private Chess960() {
	}

	/**
	 * White's back rank of start position {@code number}, from a to h, such as {@code RNBQKBNR} for 518.
	 *
	 * @throws IllegalArgumentException if {@code number} is not between 0 and 959
	 */
	public static String backRank(int number) {
		if (number < 0 || number >= POSITIONS) {
			throw new IllegalArgumentException("a Chess960 position is numbered 0 to 959: " + number);
		}
		char[] rank = new char[8];
		int n = number;
		rank[2 * (n % 4) + 1] = 'B';
		n /= 4;
		rank[2 * (n % 4)] = 'B';
		n /= 4;
		place(rank, 'Q', n % 6);
		n /= 6;
		int[] knights = KNIGHTS[n];
		// the second knight's index counts the free squares before the first one is placed
		place(rank, 'N', knights[1]);
		place(rank, 'N', knights[0]);
		place(rank, 'R', 0);
		place(rank, 'K', 0);
		place(rank, 'R', 0);
		return new String(rank);
	}

	/** The FEN of start position {@code number}, with castling rights {@code KQkq}. */
	public static String startFen(int number) {
		String white = backRank(number);
		return white.toLowerCase() + "/pppppppp/8/8/8/8/PPPPPPPP/" + white + " w KQkq - 0 1";
	}

	/** The number of the start position {@code fen} is, if it is one: the start FEN of a number, or the same with Shredder-FEN castling rights. */
	public static Optional<Integer> number(String fen) {
		if (fen == null) {
			return Optional.empty();
		}
		String[] fields = fen.strip().split("\\s+");
		if (fields.length != 6) {
			return Optional.empty();
		}
		String[] ranks = fields[0].split("/");
		if (ranks.length != 8) {
			return Optional.empty();
		}
		for (int number = 0; number < POSITIONS; number++) {
			if (backRank(number).equals(ranks[7])) {
				String start = startFen(number);
				String shredder = shredder(backRank(number));
				String asStart = String.join(" ", fields[0], fields[1], "KQkq", fields[3], fields[4], fields[5]);
				boolean rights = fields[2].equals("KQkq") || fields[2].equals(shredder);
				return rights && asStart.equals(start) ? Optional.of(number) : Optional.empty();
			}
		}
		return Optional.empty();
	}

	/** Castling rights naming the rooks' files: {@code HAha} for the standard position. */
	private static String shredder(String backRank) {
		List<Character> files = new ArrayList<>();
		for (int file = 7; file >= 0; file--) {
			if (backRank.charAt(file) == 'R') {
				files.add((char) ('A' + file));
			}
		}
		var rights = new StringBuilder();
		files.forEach(rights::append);
		files.forEach(file -> rights.append(Character.toLowerCase(file)));
		return rights.toString();
	}

	/** Puts {@code piece} on the {@code index}-th free square, from a. */
	private static void place(char[] rank, char piece, int index) {
		int free = 0;
		for (int file = 0; file < 8; file++) {
			if (rank[file] == 0) {
				if (free == index) {
					rank[file] = piece;
					return;
				}
				free++;
			}
		}
		throw new IllegalStateException("no free square " + index);
	}
}
