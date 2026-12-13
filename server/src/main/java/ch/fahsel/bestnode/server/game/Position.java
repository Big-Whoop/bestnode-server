package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.File;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Rank;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveConversionException;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A position under the rules of a variant, and the moves that can be played from it, in UCI notation.
 * <p>
 * Standard chess is chesslib as it is (ADR 0007). Chess960 (F14, ADR 0026) is chesslib without castling rights
 * plus castling of its own: chesslib writes a castle as the king's destination, which is ambiguous in Chess960
 * (king b1, rook a1: {@code b1c1} is both the long castle and a king move). Here a Chess960 castle is the king
 * moving onto its own rook ({@code b1a1}), as UCI writes it with {@code UCI_Chess960}; this class keeps the
 * castling rights as the squares of the rooks that may castle, reads them from X-FEN or Shredder-FEN, writes
 * X-FEN, and counts repetitions itself.
 * <p>
 * A position changes with {@link #play}; {@link #copy} gives an independent one.
 */
public final class Position {

	private final Variant variant;

	/** In Chess960 without castling rights: those are {@link #castlingRooks}. */
	private final Board board;

	/** Chess960: the squares of the rooks that may still castle, White's then Black's. Empty in standard. */
	private final List<Square> castlingRooks;

	/** Chess960: the position before each move and now, as the FEN's first four fields, for repetitions. */
	private final List<String> history;

	private Position(Variant variant, Board board, List<Square> castlingRooks, List<String> history) {
		this.variant = variant;
		this.board = board;
		this.castlingRooks = castlingRooks;
		this.history = history;
	}

	/**
	 * The position of {@code fen} under the rules of {@code variant} ({@code null} means standard).
	 *
	 * @throws IllegalArgumentException if {@code fen} is no FEN of the variant, or its castling rights name no rook
	 */
	public static Position of(String fen, Variant variant) {
		Variant rules = Variant.orStandard(variant);
		if (!Notation.isFen(fen, rules)) {
			throw new IllegalArgumentException("not a FEN of a " + rules.value() + " game: " + fen);
		}
		String[] fields = fen.strip().split(" ");
		var board = new Board();
		if (rules == Variant.STANDARD) {
			load(board, fen);
			return new Position(rules, board, List.of(), List.of());
		}
		String castling = fields[2];
		fields[2] = "-";
		load(board, String.join(" ", fields));
		var position = new Position(rules, board, new ArrayList<>(), new ArrayList<>());
		if (!castling.equals("-")) {
			for (char right : castling.toCharArray()) {
				position.castlingRooks.add(position.castlingRook(right));
			}
		}
		position.history.add(position.key());
		return position;
	}

	/** Whether {@code fen} is a position of the variant with one king per side, the side not to move not in check, and a legal move. */
	public static boolean playable(String fen, Variant variant) {
		try {
			var position = of(fen, variant);
			Board board = position.board;
			if (Long.bitCount(board.getBitboard(Piece.WHITE_KING)) != 1
					|| Long.bitCount(board.getBitboard(Piece.BLACK_KING)) != 1) {
				return false;
			}
			Side waiting = board.getSideToMove().flip();
			return board.squareAttackedBy(board.getKingSquare(waiting), board.getSideToMove()) == 0
					&& !position.legalMoves().isEmpty();
		}
		catch (RuntimeException e) {
			return false;
		}
	}

	private static void load(Board board, String fen) {
		try {
			board.loadFromFen(fen);
		}
		catch (RuntimeException e) {
			throw new IllegalArgumentException("chesslib cannot read " + fen, e);
		}
	}

	public Variant variant() {
		return variant;
	}

	/** An independent copy, with the same history of positions for repetitions. */
	public Position copy() {
		Board copy = board.clone();
		if (variant == Variant.STANDARD) {
			return new Position(variant, copy, List.of(), List.of());
		}
		return new Position(variant, copy, new ArrayList<>(castlingRooks), new ArrayList<>(history));
	}

	/** The position as FEN; in Chess960 with X-FEN castling rights. */
	public String fen() {
		if (variant == Variant.STANDARD) {
			return board.getFen();
		}
		String[] fields = board.getFen().split(" ");
		fields[2] = castlingField();
		return String.join(" ", fields);
	}

	public Color sideToMove() {
		return board.getSideToMove() == Side.WHITE ? Color.WHITE : Color.BLACK;
	}

	/** Every legal move, in UCI notation; in Chess960 castles as the king onto its rook. */
	public List<String> legalMoves() {
		List<String> moves = new ArrayList<>();
		board.legalMoves().forEach(move -> moves.add(move.toString()));
		if (variant == Variant.CHESS960) {
			moves.addAll(castles());
		}
		return moves;
	}

	/** Whether {@code uci} is a legal move here. */
	public boolean isLegal(String uci) {
		if (!Notation.isUciMove(uci)) {
			return false;
		}
		if (variant == Variant.CHESS960 && isCastle(uci)) {
			return castles().contains(uci);
		}
		return board.legalMoves().contains(new Move(uci, board.getSideToMove()));
	}

	/**
	 * The legal move {@code uci} in SAN, with {@code +} or {@code #}.
	 *
	 * @throws IllegalArgumentException if it is not legal here
	 */
	public String san(String uci) {
		requireLegal(uci);
		if (variant == Variant.CHESS960 && isCastle(uci)) {
			var after = copy();
			after.play(uci);
			String castle = Square.valueOf(uci.substring(2, 4).toUpperCase()).getFile().ordinal() > Square
				.valueOf(uci.substring(0, 2).toUpperCase())
				.getFile()
				.ordinal() ? "O-O" : "O-O-O";
			return castle + (after.isMate() ? "#" : after.isCheck() ? "+" : "");
		}
		var list = new MoveList(board.getFen());
		list.add(new Move(uci, board.getSideToMove()));
		try {
			return list.toSanArray()[0];
		}
		catch (MoveConversionException e) {
			throw new IllegalStateException("chesslib cannot write the legal move " + uci + " as SAN", e);
		}
	}

	/**
	 * Plays the legal move {@code uci}.
	 *
	 * @throws IllegalArgumentException if it is not legal here
	 */
	public void play(String uci) {
		requireLegal(uci);
		if (variant == Variant.STANDARD) {
			board.doMove(new Move(uci, board.getSideToMove()));
			return;
		}
		Square from = square(uci.substring(0, 2));
		Square to = square(uci.substring(2, 4));
		Side side = board.getSideToMove();
		if (isCastle(uci)) {
			castle(side, from, to);
		}
		else {
			Piece moving = board.getPiece(from);
			board.doMove(new Move(uci, side));
			if (moving.getPieceType() == PieceType.KING) {
				castlingRooks.removeIf(rook -> rook.getRank() == backRank(side));
			}
			castlingRooks.remove(from);
			castlingRooks.remove(to);
		}
		history.add(key());
	}

	private void requireLegal(String uci) {
		if (!isLegal(uci)) {
			throw new IllegalArgumentException(uci + " is not legal in " + fen());
		}
	}

	public boolean isCheck() {
		return board.isKingAttacked();
	}

	/** Checkmate: a castle is never legal in check, so chesslib's answer holds in Chess960 too. */
	public boolean isMate() {
		return board.isMated();
	}

	/** Stalemate; in Chess960 a castle can be the only legal move. */
	public boolean isStalemate() {
		return !isCheck() && legalMoves().isEmpty();
	}

	public boolean isInsufficientMaterial() {
		return board.isInsufficientMaterial();
	}

	/** Whether the position has stood three times with the same side to move, castling rights and en passant. */
	public boolean isThreefoldRepetition() {
		if (variant == Variant.STANDARD) {
			return board.isRepetition(3);
		}
		String now = history.getLast();
		return Collections.frequency(history, now) >= 3;
	}

	/** Half-moves since the last capture or pawn move. */
	public int halfMoveClock() {
		return board.getHalfMoveCounter();
	}

	/** The full-move number. */
	public int moveNumber() {
		return board.getMoveCounter();
	}

	/** Whether {@code color} has more than a lone king, king and knight, or king and bishop. */
	public boolean hasMatingMaterial(Color color) {
		Side side = color == Color.WHITE ? Side.WHITE : Side.BLACK;
		long heavyOrPawns = board.getBitboard(Piece.make(side, PieceType.PAWN))
				| board.getBitboard(Piece.make(side, PieceType.ROOK))
				| board.getBitboard(Piece.make(side, PieceType.QUEEN));
		long minors = board.getBitboard(Piece.make(side, PieceType.KNIGHT))
				| board.getBitboard(Piece.make(side, PieceType.BISHOP));
		return heavyOrPawns != 0 || Long.bitCount(minors) >= 2;
	}

	// Chess960 castling

	/** A move of the side's king onto one of its own rooks. */
	private boolean isCastle(String uci) {
		Piece moving = board.getPiece(square(uci.substring(0, 2)));
		Piece target = board.getPiece(square(uci.substring(2, 4)));
		Side side = board.getSideToMove();
		return moving == Piece.make(side, PieceType.KING) && target == Piece.make(side, PieceType.ROOK);
	}

	/** The legal castles of the side to move, as the king onto its rook. */
	private List<String> castles() {
		Side side = board.getSideToMove();
		Square king = board.getKingSquare(side);
		List<String> castles = new ArrayList<>();
		for (Square rook : castlingRooks) {
			if (rook.getRank() == backRank(side) && king.getRank() == backRank(side) && castleLegal(side, king, rook)) {
				castles.add(king.value().toLowerCase() + rook.value().toLowerCase());
			}
		}
		return castles;
	}

	/**
	 * King and rook end on g and f (towards h) or c and d (towards a). Every square between the outermost of the
	 * four is empty but for the king and the rook, and no square from the king to its destination, both included,
	 * is attacked once king and rook have left their squares; so the king is not in check, does not pass an
	 * attacked square, and is not in check after a rook that shielded it has moved.
	 */
	private boolean castleLegal(Side side, Square king, Square rook) {
		boolean towardsH = rook.getFile().ordinal() > king.getFile().ordinal();
		int kingTo = towardsH ? File.FILE_G.ordinal() : File.FILE_C.ordinal();
		int rookTo = towardsH ? File.FILE_F.ordinal() : File.FILE_D.ordinal();
		int kingFrom = king.getFile().ordinal();
		int rookFrom = rook.getFile().ordinal();
		long others = board.getBitboard() & ~king.getBitboard() & ~rook.getBitboard();
		int low = Math.min(Math.min(kingFrom, kingTo), Math.min(rookFrom, rookTo));
		int high = Math.max(Math.max(kingFrom, kingTo), Math.max(rookFrom, rookTo));
		for (int file = low; file <= high; file++) {
			if ((others & square(file, side).getBitboard()) != 0) {
				return false;
			}
		}
		Side opponent = side.flip();
		int step = Integer.signum(kingTo - kingFrom);
		for (int file = kingFrom;; file += step) {
			if (board.squareAttackedBy(square(file, side), opponent, others) != 0) {
				return false;
			}
			if (file == kingTo) {
				return true;
			}
		}
	}

	/** Plays a legal castle: king and rook to their squares, the side's rights gone, the clocks on. */
	private void castle(Side side, Square king, Square rook) {
		boolean towardsH = rook.getFile().ordinal() > king.getFile().ordinal();
		Square kingTo = square((towardsH ? File.FILE_G : File.FILE_C).ordinal(), side);
		Square rookTo = square((towardsH ? File.FILE_F : File.FILE_D).ordinal(), side);
		Piece[] after = board.boardToArray().clone();
		after[king.ordinal()] = Piece.NONE;
		after[rook.ordinal()] = Piece.NONE;
		after[kingTo.ordinal()] = Piece.make(side, PieceType.KING);
		after[rookTo.ordinal()] = Piece.make(side, PieceType.ROOK);
		String fen = placement(after) + " " + (side == Side.WHITE ? "b" : "w") + " - - " + (board.getHalfMoveCounter() + 1)
				+ " " + (board.getMoveCounter() + (side == Side.BLACK ? 1 : 0));
		board.loadFromFen(fen);
		castlingRooks.removeIf(square -> square.getRank() == backRank(side));
	}

	private static String placement(Piece[] squares) {
		var placement = new StringBuilder();
		for (int rank = 7; rank >= 0; rank--) {
			int empty = 0;
			for (int file = 0; file < 8; file++) {
				Piece piece = squares[rank * 8 + file];
				if (piece == null || piece == Piece.NONE) {
					empty++;
					continue;
				}
				if (empty > 0) {
					placement.append(empty);
					empty = 0;
				}
				placement.append(piece.getFenSymbol());
			}
			if (empty > 0) {
				placement.append(empty);
			}
			if (rank > 0) {
				placement.append('/');
			}
		}
		return placement.toString();
	}

	/** The rook a castling right of a FEN names: K/Q the outermost towards h/a, a file letter the rook there. */
	private Square castlingRook(char right) {
		Side side = Character.isUpperCase(right) ? Side.WHITE : Side.BLACK;
		Square king = board.getKingSquare(side);
		if (king == Square.NONE || king.getRank() != backRank(side)) {
			throw new IllegalArgumentException("castling right " + right + " without a king on the back rank");
		}
		Piece rookPiece = Piece.make(side, PieceType.ROOK);
		char letter = Character.toLowerCase(right);
		Square rook = Square.NONE;
		if (letter == 'k' || letter == 'q') {
			int kingFile = king.getFile().ordinal();
			int step = letter == 'k' ? -1 : 1;
			for (int file = letter == 'k' ? 7 : 0; file != kingFile; file += step) {
				if (board.getPiece(square(file, side)) == rookPiece) {
					rook = square(file, side);
					break;
				}
			}
		}
		else {
			Square named = square(letter - 'a', side);
			if (board.getPiece(named) == rookPiece) {
				rook = named;
			}
		}
		if (rook == Square.NONE || rook.getFile() == king.getFile() || castlingRooks.contains(rook)) {
			throw new IllegalArgumentException("castling right " + right + " names no rook of its own");
		}
		int kingFile = king.getFile().ordinal();
		boolean towardsH = rook.getFile().ordinal() > kingFile;
		Rank rank = rook.getRank();
		boolean sideTaken = castlingRooks.stream()
			.anyMatch(other -> other.getRank() == rank && other.getFile().ordinal() > kingFile == towardsH);
		if (sideTaken) {
			throw new IllegalArgumentException("castling right " + right + " is a second right on one side of the king");
		}
		return rook;
	}

	/** X-FEN: K/Q (k/q) for a rook that is the outermost on its side of the king, else its file. */
	private String castlingField() {
		var field = new StringBuilder();
		for (Side side : List.of(Side.WHITE, Side.BLACK)) {
			Square king = board.getKingSquare(side);
			List<Square> rooks = castlingRooks.stream()
				.filter(rook -> rook.getRank() == backRank(side))
				.sorted((a, b) -> b.getFile().ordinal() - a.getFile().ordinal())
				.toList();
			for (Square rook : rooks) {
				boolean towardsH = rook.getFile().ordinal() > king.getFile().ordinal();
				char right = outermost(side, rook, towardsH) ? (towardsH ? 'k' : 'q') : (char) ('a' + rook.getFile().ordinal());
				field.append(side == Side.WHITE ? Character.toUpperCase(right) : right);
			}
		}
		return field.isEmpty() ? "-" : field.toString();
	}

	private boolean outermost(Side side, Square rook, boolean towardsH) {
		Piece rookPiece = Piece.make(side, PieceType.ROOK);
		int step = towardsH ? 1 : -1;
		for (int file = rook.getFile().ordinal() + step; file >= 0 && file < 8; file += step) {
			if (board.getPiece(square(file, side)) == rookPiece) {
				return false;
			}
		}
		return true;
	}

	/** Placement, side to move, castling rights and en passant square. */
	private String key() {
		// the en passant square only where a capture is possible, so that a double push repeats like any move
		String[] fields = board.getFen(false, true).split(" ");
		return fields[0] + " " + fields[1] + " " + castlingField() + " " + fields[3];
	}

	private static Rank backRank(Side side) {
		return side == Side.WHITE ? Rank.RANK_1 : Rank.RANK_8;
	}

	private static Square square(int file, Side side) {
		return Square.encode(backRank(side), File.allFiles[file]);
	}

	private static Square square(String uci) {
		return Square.valueOf(uci.toUpperCase());
	}
}
