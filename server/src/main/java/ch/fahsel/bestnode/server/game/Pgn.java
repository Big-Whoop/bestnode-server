package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.Variant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Writes a finished game as PGN, with the mover's evaluation as {@code [%eval]} and the remaining clock as
 * {@code [%clk]} after each move, and {@code {book}} after a book move (F19).
 */
final class Pgn {

	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC);

	private static final int LINE = 79;

	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneOffset.UTC);

	private Pgn() {
	}

	static String write(FinishedGame game, String site) {
		return write(game, site, MachineLoad.UNKNOWN);
	}

	/** The PGN with the machine load of each side (F20) as {@code WhiteLoad} and {@code BlackLoad} where known. */
	static String write(FinishedGame game, String site, MachineLoad load) {
		GameSetup setup = game.setup();
		var pgn = new StringBuilder();
		tag(pgn, "Event", setup.event() == null ? "BestNode match" : setup.event());
		tag(pgn, "Site", site);
		tag(pgn, "Date", DATE.format(game.startedAt()));
		tag(pgn, "Round", setup.round());
		tag(pgn, "White", setup.white().label());
		tag(pgn, "Black", setup.black().label());
		tag(pgn, "Result", result(game));
		if (setup.variant() == Variant.CHESS960) {
			tag(pgn, "Variant", "Chess960");
		}
		if (setup.variant() != Variant.STANDARD || !Notation.START_FEN.equals(setup.startFen())) {
			tag(pgn, "SetUp", "1");
			tag(pgn, "FEN", setup.startFen());
		}
		if (setup.variant() == Variant.CHESS960) {
			Chess960.dfrcNumbers(setup.startFen())
				.filter(pair -> !pair.symmetric())
				.ifPresent(pair -> tag(pgn, "DFRC", pair.toString()));
		}
		if (setup.opening() != null && setup.opening().name() != null) {
			tag(pgn, "Opening", setup.opening().name());
		}
		tag(pgn, "TimeControl", timeControl(setup));
		tag(pgn, "Termination", game.termination().pgn());
		if (setup.white().engine().idName() != null) {
			tag(pgn, "WhiteEngine", setup.white().engine().idName());
		}
		if (setup.black().engine().idName() != null) {
			tag(pgn, "BlackEngine", setup.black().engine().idName());
		}
		if (load.white() != null) {
			tag(pgn, "WhiteLoad", load.white().toString());
		}
		if (load.black() != null) {
			tag(pgn, "BlackLoad", load.black().toString());
		}
		pgn.append('\n');
		movetext(pgn, game);
		return pgn.toString();
	}

	private static void movetext(StringBuilder pgn, FinishedGame game) {
		var start = Position.of(game.setup().startFen(), game.setup().variant());
		int number = start.moveNumber();
		boolean white = start.sideToMove() == Color.WHITE;
		var line = new StringBuilder();
		if (game.setup().continues() != null) {
			append(pgn, line, "{Continues the interrupted game " + game.setup().continues() + "}");
		}
		paused(pgn, line, game, 0);
		for (int i = 0; i < game.moves().size(); i++) {
			PlayedMove move = game.moves().get(i);
			var token = new StringBuilder();
			if (white) {
				token.append(number).append(". ");
			}
			else if (i == 0) {
				token.append(number).append("... ");
			}
			if (move.book()) {
				// a book move, as cutechess-cli marks it: no clock and no evaluation (F19)
				token.append(move.san()).append(" {book}");
				append(pgn, line, token.toString());
				paused(pgn, line, game, i + 1);
				if (!white) {
					number++;
				}
				white = !white;
				continue;
			}
			token.append(move.san()).append(" {");
			String eval = eval(move.analysis());
			if (eval != null) {
				token.append("[%eval ").append(eval).append("] ");
			}
			token.append("[%clk ").append(clock(move.clockAfterMs())).append("]}");
			append(pgn, line, token.toString());
			paused(pgn, line, game, i + 1);
			if (!white) {
				number++;
			}
			white = !white;
		}
		if (game.termination() == Termination.ADJUDICATION && game.reason() != null) {
			append(pgn, line, "{Adjudicated: " + game.reason().replaceFirst(": ", ", ").replace('}', ')') + "}");
		}
		if (game.interrupted()) {
			append(pgn, line, "{Interrupted: " + game.reason().replace('}', ')') + "}");
		}
		append(pgn, line, result(game));
		pgn.append(line).append('\n');
	}

	/** The admin's pauses that held the game after {@code ply} moves (F24), as comments. */
	private static void paused(StringBuilder pgn, StringBuilder line, FinishedGame game, int ply) {
		for (GamePause pause : game.pauses()) {
			if (pause.ply() == ply) {
				append(pgn, line, "{Paused " + TIME.format(pause.from()) + "–" + TIME.format(pause.to()) + " UTC}");
			}
		}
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

	/**
	 * The mover's evaluation as {@code [%eval]} writes it: from White's view, in pawns or {@code #n}, with the
	 * depth after a comma; {@code null} without a score.
	 */
	static String eval(Analysis analysis) {
		if (analysis == null || analysis.best().score() == null) {
			return null;
		}
		AnalysisLine best = analysis.best();
		int sign = analysis.color() == Color.WHITE ? 1 : -1;
		String value;
		if (best.score().mate() != null) {
			value = "#" + sign * best.score().mate();
		}
		else if (best.score().cp() != null) {
			value = String.format(Locale.ROOT, "%.2f", sign * best.score().cp() / 100.0);
		}
		else {
			return null;
		}
		return best.depth() == null ? value : value + "," + best.depth();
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
