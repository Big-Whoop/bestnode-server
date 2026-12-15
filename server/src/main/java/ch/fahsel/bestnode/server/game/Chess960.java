package ch.fahsel.bestnode.server.game;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

	/** The number of every back rank, from {@link #backRank}. */
	private static final Map<String, Integer> NUMBERS = numbers();

	private Chess960() {
	}

	/**
	 * A Double Fischer Random position (F39): White's back rank from Chess960 number {@code white}, Black's from
	 * {@code black}.
	 *
	 * @param white White's number, 0 to 959
	 * @param black Black's number, 0 to 959
	 */
	public record Dfrc(int white, int black) {

		/** Whether both sides have the same back rank: an ordinary Chess960 position. */
		public boolean symmetric() {
			return white == black;
		}

		/** The pair as shown and written in the PGN: {@code 518/312}. */
		@Override
		public String toString() {
			return white + "/" + black;
		}
	}

	/**
	 * The start FEN of the DFRC position with White's back rank {@code white} and Black's {@code black}, castling
	 * rights {@code KQkq} (F39). {@code dfrcStartFen(n, n)} is {@link #startFen(int) startFen(n)}.
	 */
	public static String dfrcStartFen(int white, int black) {
		return backRank(black).toLowerCase() + "/pppppppp/8/8/8/8/PPPPPPPP/" + backRank(white) + " w KQkq - 0 1";
	}

	/**
	 * The number pair of the DFRC start position {@code fen} is, if it is one: both back ranks Chess960 arrangements,
	 * pawns at home, nothing else on the board, White to move with all four castling rights as X-FEN {@code KQkq} or
	 * Shredder-FEN, counters {@code 0 1} (F39). A Chess960 start position is the pair of its number with itself.
	 */
	public static Optional<Dfrc> dfrcNumbers(String fen) {
		if (fen == null) {
			return Optional.empty();
		}
		String[] fields = fen.strip().split("\\s+");
		if (fields.length != 6 || !fields[1].equals("w") || !fields[3].equals("-") || !fields[4].equals("0")
				|| !fields[5].equals("1")) {
			return Optional.empty();
		}
		String[] ranks = fields[0].split("/");
		if (ranks.length != 8 || !ranks[1].equals("pppppppp") || !ranks[6].equals("PPPPPPPP")) {
			return Optional.empty();
		}
		for (int rank = 2; rank < 6; rank++) {
			if (!ranks[rank].equals("8")) {
				return Optional.empty();
			}
		}
		Integer white = NUMBERS.get(ranks[7]);
		Integer black = ranks[0].equals(ranks[0].toLowerCase()) ? NUMBERS.get(ranks[0].toUpperCase()) : null;
		if (white == null || black == null) {
			return Optional.empty();
		}
		String shredder = rookFiles(ranks[7]).toUpperCase() + rookFiles(ranks[0].toUpperCase());
		boolean rights = fields[2].equals("KQkq") || fields[2].equals(shredder);
		return rights ? Optional.of(new Dfrc(white, black)) : Optional.empty();
	}

	/** The files of the rooks of a back rank, from h to a, in lower case. */
	private static String rookFiles(String backRank) {
		var files = new StringBuilder();
		for (int file = 7; file >= 0; file--) {
			if (backRank.charAt(file) == 'R') {
				files.append((char) ('a' + file));
			}
		}
		return files.toString();
	}

	private static Map<String, Integer> numbers() {
		Map<String, Integer> numbers = new HashMap<>();
		for (int number = 0; number < POSITIONS; number++) {
			numbers.put(backRank(number), number);
		}
		return Map.copyOf(numbers);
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
