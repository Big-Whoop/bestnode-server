package ch.fahsel.bestnode.server.book;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Position;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the openings of a book file (F19): an EPD line or a PGN game at a time, into an opening or the reason it is
 * skipped. Pure functions; {@link Books} feeds them the lines of an upload.
 */
final class BookReader {

	/** The move counters of a full FEN after the four EPD fields, and what follows them. */
	private static final Pattern COUNTERS = Pattern.compile("^(\\d+)\\s+(\\d+)(?:\\s+(.*))?$");

	/** A tag pair of PGN. */
	private static final Pattern TAG = Pattern.compile("^\\[([A-Za-z0-9_]+)\\s+\"((?:[^\"\\\\]|\\\\.)*)\"\\s*]\\s*$");

	/** A move in SAN other than a castle: piece, the from file and rank where given, the target and a promotion. */
	private static final Pattern SAN = Pattern.compile("^([KQRBNP])?([a-h])?([1-8])?[x:]?([a-h][1-8])(?:=?([QRBNqrbn]))?$");

	private static final Pattern CASTLE = Pattern.compile("^[O0]-[O0](-[O0])?$");

	private static final Pattern MOVE_NUMBER = Pattern.compile("^\\d+\\.+");

	/** The most problems an upload reports. */
	static final int MAX_PROBLEMS = 20;

	private BookReader() {
	}

	/**
	 * An opening read from a file.
	 *
	 * @param fen the start position
	 * @param moves the moves from it, in UCI notation
	 * @param name the opening's name, or {@code null}
	 */
	record Candidate(String fen, List<String> moves, String name) {
	}

	/**
	 * What one EPD line or PGN game gave: an opening, or the reason it was skipped.
	 *
	 * @param line the line of the file it starts on, from 1
	 * @param opening the opening, or {@code null}
	 * @param problem why it was skipped, or {@code null}
	 */
	record Read(int line, Candidate opening, String problem) {

		static Read of(int line, Candidate opening) {
			return new Read(line, opening, null);
		}

		static Read skipped(int line, String problem) {
			return new Read(line, null, problem);
		}
	}

	/** An EPD line as an opening; empty for an empty line or a comment starting with {@code #}. */
	static Optional<Read> epd(int line, String text, Variant variant) {
		String stripped = text.strip();
		if (stripped.isEmpty() || stripped.startsWith("#")) {
			return Optional.empty();
		}
		String[] parts = stripped.split("\\s+", 5);
		if (parts.length < 4) {
			return Optional.of(Read.skipped(line, "not an EPD position"));
		}
		String rest = parts.length == 5 ? parts[4] : "";
		String halfMoves = "0";
		String fullMove = "1";
		Matcher counters = COUNTERS.matcher(rest);
		if (counters.matches()) {
			halfMoves = counters.group(1);
			fullMove = counters.group(2);
			rest = counters.group(3) == null ? "" : counters.group(3);
		}
		Map<String, String> operations = operations(rest);
		if (operations.containsKey("hmvc")) {
			halfMoves = operations.get("hmvc");
		}
		if (operations.containsKey("fmvn")) {
			fullMove = operations.get("fmvn");
		}
		if (!halfMoves.matches("\\d{1,4}") || !fullMove.matches("\\d{1,4}") || fullMove.equals("0")) {
			return Optional.of(Read.skipped(line, "move counters that are no numbers"));
		}
		String fen = String.join(" ", parts[0], parts[1], parts[2], parts[3], halfMoves, fullMove);
		if (!Position.playable(fen, variant) || !castlesInPlace(fen, variant)) {
			return Optional.of(Read.skipped(line, "not a playable " + describe(variant) + " position"));
		}
		String name = operations.containsKey("id") ? operations.get("id") : operations.get("c0");
		return Optional.of(Read.of(line, new Candidate(fen, List.of(), name(name))));
	}

	/** The operations of an EPD line, opcode to operand without quotes; the first of a repeated opcode counts. */
	static Map<String, String> operations(String text) {
		Map<String, String> operations = new HashMap<>();
		var operation = new StringBuilder();
		boolean quoted = false;
		for (char c : (text + ";").toCharArray()) {
			if (c == '"') {
				quoted = !quoted;
				operation.append(c);
			}
			else if (c == ';' && !quoted) {
				String each = operation.toString().strip();
				operation.setLength(0);
				if (each.isEmpty()) {
					continue;
				}
				String[] split = each.split("\\s+", 2);
				String operand = split.length == 2 ? split[1].strip() : "";
				if (operand.length() >= 2 && operand.startsWith("\"") && operand.endsWith("\"")) {
					operand = operand.substring(1, operand.length() - 1);
				}
				operations.putIfAbsent(split[0], operand);
			}
			else {
				operation.append(c);
			}
		}
		return operations;
	}

	/**
	 * A PGN game as an opening: from its {@code FEN} tag or the start position, its main line in SAN; empty for lines
	 * without tags and moves.
	 */
	static Optional<Read> pgn(int line, List<String> lines, Variant variant) {
		Map<String, String> tags = new HashMap<>();
		var movetext = new StringBuilder();
		for (String each : lines) {
			String stripped = each.strip();
			Matcher tag = TAG.matcher(stripped);
			if (tag.matches()) {
				tags.putIfAbsent(tag.group(1), tag.group(2).replace("\\\"", "\"").replace("\\\\", "\\"));
			}
			else if (!stripped.startsWith("%")) {
				movetext.append(each).append('\n');
			}
		}
		List<String> sans = sanTokens(movetext.toString());
		if (tags.isEmpty() && sans.isEmpty()) {
			return Optional.empty();
		}
		String tagged = tags.get("Variant");
		// lichess writes "From Position" for any game from a FEN: the book's own variant
		if (tagged != null && !tagged.isBlank() && !fromPosition(tagged) && !variantOf(tagged).equals(Optional.of(variant))) {
			return Optional.of(Read.skipped(line, "a " + tagged + " game, not " + describe(variant)));
		}
		String fen = tags.getOrDefault("FEN", Notation.START_FEN).strip();
		Position position;
		try {
			position = Position.of(fen, variant);
		}
		catch (IllegalArgumentException e) {
			return Optional.of(Read.skipped(line, "its FEN is not a " + describe(variant) + " position"));
		}
		if (!Position.playable(fen, variant) || !castlesInPlace(fen, variant)) {
			return Optional.of(Read.skipped(line, "its FEN is not a playable " + describe(variant) + " position"));
		}
		List<String> moves = new ArrayList<>();
		for (String san : sans) {
			Optional<String> uci = uci(position, san);
			if (uci.isEmpty()) {
				return Optional.of(Read.skipped(line, "illegal move " + san + " at ply " + (moves.size() + 1)));
			}
			position.play(uci.get());
			moves.add(uci.get());
		}
		if (!Position.playable(position.fen(), variant)) {
			return Optional.of(Read.skipped(line, "the line ends the game"));
		}
		String name = tags.get("Opening");
		String variation = tags.get("Variation");
		if (name != null && variation != null && !variation.isBlank()) {
			name = name + ", " + variation;
		}
		if (name == null || name.isBlank()) {
			name = tags.get("ECO");
		}
		return Optional.of(Read.of(line, new Candidate(fen, moves, name(name))));
	}

	/**
	 * Whether a standard position's castling rights fit its pieces: each right needs the king on e1 or e8 and the rook
	 * in its corner. A Chess960 arrangement is not a standard position; Chess960 positions are checked by
	 * {@link Position}.
	 */
	static boolean castlesInPlace(String fen, Variant variant) {
		if (variant != Variant.STANDARD) {
			return true;
		}
		String[] fields = fen.split(" ");
		String[] ranks = fields[0].split("/");
		String castles = fields[2];
		return ranks.length == 8 && castles.chars().allMatch(right -> switch (right) {
			case '-' -> true;
			case 'K' -> at(ranks[7], 4) == 'K' && at(ranks[7], 7) == 'R';
			case 'Q' -> at(ranks[7], 4) == 'K' && at(ranks[7], 0) == 'R';
			case 'k' -> at(ranks[0], 4) == 'k' && at(ranks[0], 7) == 'r';
			case 'q' -> at(ranks[0], 4) == 'k' && at(ranks[0], 0) == 'r';
			default -> false;
		});
	}

	/** The piece on a file of a FEN rank, or a space for an empty square. */
	private static char at(String rank, int file) {
		int square = 0;
		for (char c : rank.toCharArray()) {
			if (Character.isDigit(c)) {
				square += c - '0';
			}
			else {
				if (square == file) {
					return c;
				}
				square++;
			}
			if (square > file) {
				return ' ';
			}
		}
		return ' ';
	}

	private static boolean fromPosition(String tag) {
		return tag.strip().toLowerCase(Locale.ROOT).replace(" ", "").equals("fromposition");
	}

	/** The variant a PGN {@code Variant} tag names, if BestNode knows it. */
	private static Optional<Variant> variantOf(String tag) {
		String value = tag.strip().toLowerCase(Locale.ROOT).replace(" ", "");
		return switch (value) {
			case "standard", "normal" -> Optional.of(Variant.STANDARD);
			case "chess960", "fischerandom", "fischerrandom", "frc" -> Optional.of(Variant.CHESS960);
			default -> Optional.empty();
		};
	}

	/** The moves of PGN movetext without move numbers, comments, variations, NAGs and the result. */
	static List<String> sanTokens(String movetext) {
		List<String> tokens = new ArrayList<>();
		var token = new StringBuilder();
		int depth = 0;
		boolean brace = false;
		boolean rest = false;
		for (char c : movetext.toCharArray()) {
			if (brace) {
				brace = c != '}';
				continue;
			}
			if (rest) {
				rest = c != '\n';
				continue;
			}
			switch (c) {
				case '{' -> {
					add(tokens, token, depth);
					brace = true;
				}
				case ';' -> {
					add(tokens, token, depth);
					rest = true;
				}
				case '(' -> {
					add(tokens, token, depth);
					depth++;
				}
				case ')' -> {
					add(tokens, token, depth);
					depth = Math.max(0, depth - 1);
				}
				default -> {
					if (Character.isWhitespace(c)) {
						add(tokens, token, depth);
					}
					else {
						token.append(c);
					}
				}
			}
		}
		add(tokens, token, depth);
		return tokens;
	}

	private static void add(List<String> tokens, StringBuilder token, int depth) {
		String text = MOVE_NUMBER.matcher(token.toString()).replaceFirst("");
		token.setLength(0);
		if (depth > 0 || text.isEmpty() || text.startsWith("$") || text.matches("[!?]+") || text.equals("*") || text.equals("1-0")
				|| text.equals("0-1") || text.equals("1/2-1/2")) {
			return;
		}
		tokens.add(text);
	}

	/** The legal move a SAN names here, if exactly one. */
	static Optional<String> uci(Position position, String san) {
		String clean = san.replaceAll("[+#!?]+$", "").replace("e.p.", "").strip();
		char[] board = squares(position.fen());
		List<String> legal = position.legalMoves();
		if (CASTLE.matcher(clean).matches()) {
			String castle = clean.replace('0', 'O');
			List<String> castles = legal.stream()
				.filter(uci -> Character.toUpperCase(board[index(uci.substring(0, 2))]) == 'K')
				.filter(uci -> position.san(uci).replaceAll("[+#]", "").equals(castle))
				.toList();
			return castles.size() == 1 ? Optional.of(castles.getFirst()) : Optional.empty();
		}
		Matcher move = SAN.matcher(clean);
		if (!move.matches()) {
			return Optional.empty();
		}
		char piece = move.group(1) == null ? 'P' : move.group(1).charAt(0);
		String fromFile = move.group(2);
		String fromRank = move.group(3);
		String target = move.group(4);
		String promotion = move.group(5) == null ? "" : move.group(5).toLowerCase(Locale.ROOT);
		List<String> matching = legal.stream()
			.filter(uci -> uci.substring(2, 4).equals(target))
			.filter(uci -> Character.toUpperCase(board[index(uci.substring(0, 2))]) == piece)
			.filter(uci -> fromFile == null || uci.charAt(0) == fromFile.charAt(0))
			.filter(uci -> fromRank == null || uci.charAt(1) == fromRank.charAt(0))
			.filter(uci -> uci.substring(4).equals(promotion))
			// a Chess960 castle is a king onto its own rook; in SAN that is O-O, never a king move
			.filter(uci -> piece != 'K' || !position.san(uci).startsWith("O-O"))
			.toList();
		return matching.size() == 1 ? Optional.of(matching.getFirst()) : Optional.empty();
	}

	/** The pieces of a FEN by square, a1 = 0 to h8 = 63, as FEN letters; a space for an empty square. */
	private static char[] squares(String fen) {
		char[] squares = new char[64];
		Arrays.fill(squares, ' ');
		String[] ranks = fen.split(" ")[0].split("/");
		for (int rank = 0; rank < 8; rank++) {
			int file = 0;
			for (char c : ranks[7 - rank].toCharArray()) {
				if (Character.isDigit(c)) {
					file += c - '0';
				}
				else {
					squares[rank * 8 + file++] = c;
				}
			}
		}
		return squares;
	}

	private static int index(String square) {
		return (square.charAt(1) - '1') * 8 + square.charAt(0) - 'a';
	}

	/** A name as it is stored: stripped of control characters, at most 200 characters, {@code null} for none. */
	private static String name(String name) {
		if (name == null) {
			return null;
		}
		String clean = name.replaceAll("\\p{Cntrl}", " ").strip();
		if (clean.isEmpty() || clean.equals("?")) {
			return null;
		}
		return clean.length() > 200 ? clean.substring(0, 200) : clean;
	}

	private static String describe(Variant variant) {
		return variant == Variant.CHESS960 ? "Chess960" : "standard";
	}
}
