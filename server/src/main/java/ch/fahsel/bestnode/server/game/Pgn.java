package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Notation;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveConversionException;
import com.github.bhlangonijr.chesslib.move.MoveList;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Writes a finished game as PGN, with the remaining clock after each move as {@code [%clk]}. */
final class Pgn {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC);

	private static final int LINE = 79;

	private Pgn() {
	}

	static String write(FinishedGame game, String site) {
		GameSetup setup = game.setup();
		var pgn = new StringBuilder();
		tag(pgn, "Event", "BestNode match");
		tag(pgn, "Site", site);
		tag(pgn, "Date", DATE.format(game.startedAt()));
		tag(pgn, "Round", Integer.toString(setup.round()));
		tag(pgn, "White", setup.white().displayName());
		tag(pgn, "Black", setup.black().displayName());
		tag(pgn, "Result", result(game));
		if (!Notation.START_FEN.equals(setup.startFen())) {
			tag(pgn, "SetUp", "1");
			tag(pgn, "FEN", setup.startFen());
		}
		tag(pgn, "TimeControl", timeControl(setup));
		tag(pgn, "Termination", game.termination().pgn());
		if (setup.white().engine().idName() != null) {
			tag(pgn, "WhiteEngine", setup.white().engine().idName());
		}
		if (setup.black().engine().idName() != null) {
			tag(pgn, "BlackEngine", setup.black().engine().idName());
		}
		pgn.append('\n');
		movetext(pgn, game);
		return pgn.toString();
	}

	private static void movetext(StringBuilder pgn, FinishedGame game) {
		String[] san = san(game);
		var board = new Board();
		board.loadFromFen(game.setup().startFen());
		int number = board.getMoveCounter();
		boolean white = board.getSideToMove() == Side.WHITE;
		var line = new StringBuilder();
		for (int i = 0; i < san.length; i++) {
			var token = new StringBuilder();
			if (white) {
				token.append(number).append(". ");
			}
			else if (i == 0) {
				token.append(number).append("... ");
			}
			token.append(san[i]).append(" {[%clk ").append(clock(game.moves().get(i).clockAfterMs())).append("]}");
			append(pgn, line, token.toString());
			if (!white) {
				number++;
			}
			white = !white;
		}
		append(pgn, line, result(game));
		pgn.append(line).append('\n');
	}

	private static void append(StringBuilder pgn, StringBuilder line, String token) {
		if (!line.isEmpty() && line.length() + 1 + token.length() > LINE) {
			pgn.append(line).append('\n');
			line.setLength(0);
		}
		if (!line.isEmpty()) {
			line.append(' ');
		}
		line.append(token);
	}

	private static String[] san(FinishedGame game) {
		var list = new MoveList(game.setup().startFen());
		var board = new Board();
		board.loadFromFen(game.setup().startFen());
		for (PlayedMove played : game.moves()) {
			var move = new Move(played.uci(), board.getSideToMove());
			board.doMove(move);
			list.add(move);
		}
		try {
			return list.toSanArray();
		}
		catch (MoveConversionException e) {
			throw new IllegalStateException("The arbiter accepted a move chesslib cannot write as SAN", e);
		}
	}

	private static String result(FinishedGame game) {
		return game.result() == null ? "*" : game.result().pgn();
	}

	private static String timeControl(GameSetup setup) {
		return seconds(setup.timeControl().initialMs()) + "+" + seconds(setup.timeControl().incrementMs());
	}

	private static String seconds(long ms) {
		return ms % 1000 == 0 ? Long.toString(ms / 1000) : String.format(Locale.ROOT, "%.1f", ms / 1000.0);
	}

	static String clock(long ms) {
		long tenths = Math.max(0, ms) / 100;
		return String.format(Locale.ROOT, "%d:%02d:%02d.%d", tenths / 36000, tenths / 600 % 60, tenths / 10 % 60,
				tenths % 10);
	}

	private static void tag(StringBuilder pgn, String name, String value) {
		String clean = value.replaceAll("\\p{Cntrl}", " ");
		pgn.append('[').append(name).append(" \"").append(clean.replace("\\", "\\\\").replace("\"", "\\\""))
			.append("\"]\n");
	}
}
