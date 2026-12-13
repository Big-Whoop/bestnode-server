package ch.fahsel.bestnode.server.tablebase;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.CastleRight;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The Syzygy WDL tables of some directories (F16, ADR 0028): which complete set they hold, and the value of a
 * position in them. The capture resolution of Fathom's {@code probe_wdl} and {@code probe_ab} is ported here, with
 * chesslib generating the moves; the tables themselves are {@link WdlTable}.
 * <p>
 * Everything here reads files and may wait for the disk: {@link #open} and {@link #probe} run only off the event loop,
 * on the scheduler of {@code BlockingEdge}. A table is mapped on its first probe and kept.
 */
public final class SyzygyTablebase {

	private static final Logger LOG = LoggerFactory.getLogger(SyzygyTablebase.class);

	/** What a WDL file's size leaves over 64-byte blocks: Fathom's check for a file cut short. */
	private static final int SIZE_REMAINDER = 16;

	private static final PieceType[] TYPES = { null, PieceType.PAWN, PieceType.KNIGHT, PieceType.BISHOP, PieceType.ROOK,
			PieceType.QUEEN, PieceType.KING };

	private final int pieces;

	/** The usable tables by material, White's first, in both orders of the sides. */
	private final Map<String, Table> files;

	private final String summary;

	/** The tables opened so far; empty for one that could not be read, so that it is reported once. */
	private final Map<String, Optional<WdlTable>> opened = new ConcurrentHashMap<>();

	private SyzygyTablebase(int pieces, Map<String, Table> files, String summary) {
		this.pieces = pieces;
		this.files = files;
		this.summary = summary;
	}

	/** No tables. */
	public static SyzygyTablebase none() {
		return new SyzygyTablebase(0, Map.of(), "Syzygy tablebases: none configured");
	}

	/**
	 * Lists the directories and finds the largest complete set of WDL tables in them, at most {@code maxPieces}.
	 * Missing directories, files cut short and incomplete sets are logged as warnings; a table found in two
	 * directories is taken from the first.
	 */
	public static SyzygyTablebase open(List<Path> directories, int maxPieces) {
		Map<String, Path> found = new LinkedHashMap<>();
		int listed = 0;
		for (Path directory : directories) {
			if (!Files.isDirectory(directory)) {
				LOG.warn("Syzygy directory {} does not exist or is not a directory", directory);
				continue;
			}
			listed++;
			List<Path> files;
			try (Stream<Path> entries = Files.list(directory)) {
				files = entries.filter(path -> path.getFileName().toString().endsWith(".rtbw")).sorted().toList();
			}
			catch (IOException | UncheckedIOException e) {
				LOG.warn("Syzygy directory {} cannot be read: {}", directory, e.getMessage());
				continue;
			}
			for (Path file : files) {
				// one file that cannot be read (a dangling link, say) costs only its own table
				try {
					long size = Files.size(file);
					if (size % 64 != SIZE_REMAINDER) {
						LOG.warn("Syzygy table {} is incomplete ({} bytes) and is not used", file, size);
						continue;
					}
					found.putIfAbsent(file.getFileName().toString().replace(".rtbw", ""), file);
				}
				catch (IOException e) {
					LOG.warn("Syzygy table {} cannot be read and is not used: {}", file, e.getMessage());
				}
			}
		}
		int complete = 0;
		for (int n = Material.MIN_PIECES; n <= Material.MAX_PIECES; n++) {
			List<String> level = Material.tables(n);
			long present = level.stream().filter(found::containsKey).count();
			if (present == level.size()) {
				complete = n;
				continue;
			}
			if (present > 0) {
				LOG.warn("Syzygy {}-piece tables are incomplete ({} of {}) and are not used", n, present, level.size());
			}
			break;
		}
		int capped = Math.min(complete, maxPieces);
		int usable = capped < Material.MIN_PIECES ? 0 : capped;
		Map<String, Table> files = new HashMap<>();
		for (int n = Material.MIN_PIECES; n <= usable; n++) {
			for (String name : Material.tables(n)) {
				var table = new Table(name, found.get(name));
				files.put(name, table);
				files.put(Material.mirrored(name), table);
			}
		}
		String summary = usable == 0
				? "Syzygy WDL tables: no complete set (" + found.size() + " files in " + listed + " directories)"
				: "Syzygy WDL tables complete up to " + usable + " pieces (" + found.size() + " files in " + listed
						+ (listed == 1 ? " directory)" : " directories)");
		LOG.info(summary);
		return new SyzygyTablebase(usable, files, summary);
	}

	/**
	 * For tests: every table found in the directories, also those of an incomplete set, so that small test sets can
	 * be probed; the pieces are those of the largest table found.
	 */
	static SyzygyTablebase openAll(List<Path> directories) {
		Map<String, Table> files = new HashMap<>();
		int largest = 0;
		for (Path directory : directories) {
			try (Stream<Path> entries = Files.list(directory)) {
				for (Path file : entries.filter(path -> path.getFileName().toString().endsWith(".rtbw")).toList()) {
					String name = file.getFileName().toString().replace(".rtbw", "");
					var table = new Table(name, file);
					files.putIfAbsent(name, table);
					files.putIfAbsent(Material.mirrored(name), table);
					largest = Math.max(largest, Material.pieces(name));
				}
			}
			catch (IOException e) {
				throw new TablebaseException("cannot list " + directory, e);
			}
		}
		return new SyzygyTablebase(largest, files, "all tables found");
	}

	/** The most pieces a position may have to be probed: 0 without tables, else 3 to 7. */
	public int pieces() {
		return pieces;
	}

	/** One line on what was found, as logged at the start. */
	public String summary() {
		return summary;
	}

	/**
	 * Whether a position can be looked up in tables of up to {@code maxPieces} pieces: it has no castling rights and
	 * at most that many pieces, kings included.
	 */
	public static boolean probeable(String fen, int maxPieces) {
		String[] fields = fen.strip().split(" ");
		if (fields.length < 3 || !fields[2].equals("-")) {
			return false;
		}
		long pieces = fields[0].chars().filter(Character::isLetter).count();
		return pieces >= 2 && pieces <= maxPieces;
	}

	/** The material of a position as the tables name it, White's first: {@code KRPvKR}. */
	public static String material(String fen) {
		int[] white = new int[7];
		int[] black = new int[7];
		String placement = fen.strip().split(" ")[0];
		for (char c : placement.toCharArray()) {
			int type = " PNBRQK".indexOf(Character.toUpperCase(c));
			if (type >= 1) {
				(Character.isUpperCase(c) ? white : black)[type]++;
			}
		}
		return Material.side(white) + "v" + Material.side(black);
	}

	/**
	 * The value of a position for the side to move, with the 50-move counter taken as reset: empty when the position
	 * has castling rights or more pieces than the tables, or when a table it needs cannot be read (logged once).
	 */
	public Optional<Wdl> probe(String fen) {
		if (pieces == 0 || !probeable(fen, pieces)) {
			return Optional.empty();
		}
		var board = new Board();
		try {
			board.loadFromFen(fen);
		}
		catch (RuntimeException e) {
			return Optional.empty();
		}
		if (board.getCastleRight(Side.WHITE) != CastleRight.NONE || board.getCastleRight(Side.BLACK) != CastleRight.NONE) {
			return Optional.empty();
		}
		try {
			return Optional.of(Wdl.of(probeWdl(board)));
		}
		catch (TablebaseException e) {
			LOG.debug("No tablebase value for {}: {}", fen, e.getMessage());
			return Optional.empty();
		}
		catch (RuntimeException e) {
			// a failed probe decides nothing and never ends a game (spec), whatever the move generator threw
			LOG.warn("Probing {} failed: {}", fen, e.toString());
			return Optional.empty();
		}
	}

	/** Fathom's {@code probe_wdl}: the value of the position, with captures and en passant resolved. */
	private int probeWdl(Board board) {
		int bestCap = -3;
		int bestEp = -3;
		for (Move move : board.legalMoves()) {
			if (!isCapture(board, move)) {
				continue;
			}
			boolean enPassant = isEnPassant(board, move);
			board.doMove(move);
			int v = -probeAb(board, -2, -bestCap);
			board.undoMove();
			if (v > bestCap) {
				if (v == 2) {
					return 2;
				}
				if (!enPassant) {
					bestCap = v;
				}
				else if (v > bestEp) {
					bestEp = v;
				}
			}
		}
		int v = probeTable(board);
		if (bestEp > bestCap) {
			if (bestEp > v) {
				return bestEp;
			}
			bestCap = bestEp;
		}
		if (bestCap >= v) {
			return bestCap;
		}
		if (bestEp > -3 && v == 0) {
			// Stalemate without the en passant capture: the capture is the only move.
			boolean otherMove = board.legalMoves().stream().anyMatch(move -> !isEnPassant(board, move));
			if (!otherMove && !board.isKingAttacked()) {
				return bestEp;
			}
		}
		return v;
	}

	/** Fathom's {@code probe_ab}: alpha-beta over captures down to the tables; never with an en passant square. */
	private int probeAb(Board board, int alpha, int beta) {
		int best = alpha;
		for (Move move : board.legalMoves()) {
			if (!isCapture(board, move)) {
				continue;
			}
			board.doMove(move);
			int v = -probeAb(board, -beta, -best);
			board.undoMove();
			if (v > best) {
				if (v >= beta) {
					return v;
				}
				best = v;
			}
		}
		int v = probeTable(board);
		return best >= v ? best : v;
	}

	private int probeTable(Board board) {
		String material = material(board);
		if (material.equals("KvK")) {
			return 0;
		}
		Table entry = files.get(material);
		if (entry == null) {
			throw new TablebaseException("no table " + material);
		}
		WdlTable table = opened.computeIfAbsent(entry.name(), name -> open(name, entry.file()))
			.orElseThrow(() -> new TablebaseException("table " + entry.name() + " cannot be read"));
		return table.probe(new ChesslibBoard(board), material);
	}

	private static Optional<WdlTable> open(String name, Path file) {
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			MemorySegment mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size(), Arena.ofAuto());
			return Optional.of(new WdlTable(name, mapped));
		}
		catch (IOException | TablebaseException e) {
			LOG.warn("Syzygy table {} cannot be read and is not used: {}", file, e.getMessage());
			return Optional.empty();
		}
	}

	private static String material(Board board) {
		int[] white = new int[7];
		int[] black = new int[7];
		for (int type = 1; type <= 6; type++) {
			white[type] = Long.bitCount(board.getBitboard(Piece.make(Side.WHITE, TYPES[type])));
			black[type] = Long.bitCount(board.getBitboard(Piece.make(Side.BLACK, TYPES[type])));
		}
		return Material.side(white) + "v" + Material.side(black);
	}

	private static boolean isCapture(Board board, Move move) {
		return board.getPiece(move.getTo()) != Piece.NONE || isEnPassant(board, move);
	}

	private static boolean isEnPassant(Board board, Move move) {
		return board.getPiece(move.getFrom()).getPieceType() == PieceType.PAWN && board.getPiece(move.getTo()) == Piece.NONE
				&& move.getFrom().getFile() != move.getTo().getFile();
	}

	/** A chesslib board as a table reads it. */
	private record ChesslibBoard(Board board) implements WdlTable.Board {

		@Override
		public long pieces(boolean white, int type) {
			return board.getBitboard(Piece.make(white ? Side.WHITE : Side.BLACK, TYPES[type]));
		}

		@Override
		public boolean whiteToMove() {
			return board.getSideToMove() == Side.WHITE;
		}
	}

	/** A table: its name, as Fathom calls it, and its file. */
	private record Table(String name, Path file) {
	}
}
