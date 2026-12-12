package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.GameSetup;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What a tournament is: the same for every entrant. Fields a request leaves out are {@code null} until
 * {@link #withDefaults} fills them.
 *
 * @param name 1 to 80 characters, unique
 * @param format round robin or double round robin
 * @param initialMs base time, 1 s to 6 h
 * @param incrementMs increment, 0 to 60 s
 * @param multiPv lines each engine searches, 1 to 8
 * @param ponder whether engines ponder
 * @param access open or closed
 * @param allowedClients the clients that may enter a closed tournament
 * @param maxEntrants the most entries, or {@code null}
 * @param absentTimeoutMs how long an entry may be absent while it has games to play, 1 min to 24 h
 * @param startFens the start positions by round, empty for the standard one
 * @param overtimeMs how long interrupted games that wait for a resume still may be resumed once every other game
 *        is done (in round by round mode: every other game of the round), 0 to 7 days (F06)
 * @param roundMode when the games of a round may start (F11); {@code null} in settings stored before F11, which
 *        play with available opponents
 */
public record TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
		Boolean ponder, Access access, List<String> allowedClients, Integer maxEntrants, Long absentTimeoutMs,
		List<String> startFens, Long overtimeMs, RoundMode roundMode) {

	static final int MAX_NAME = 80;

	static final long MIN_INITIAL_MS = 1_000;

	static final long MAX_INITIAL_MS = 6 * 3_600_000L;

	static final long MAX_INCREMENT_MS = 60_000;

	static final long MIN_ABSENT_MS = 60_000;

	static final long MAX_ABSENT_MS = 24 * 3_600_000L;

	static final int MAX_START_FENS = 100;

	static final long MAX_OVERTIME_MS = 7 * 24 * 3_600_000L;

	public TournamentSettings {
		allowedClients = allowedClients == null ? List.of() : List.copyOf(allowedClients);
		startFens = startFens == null ? List.of() : List.copyOf(startFens);
	}

	/** Settings without overtime, as before F06, with available opponents, as before F11. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Access access, List<String> allowedClients, Integer maxEntrants, Long absentTimeoutMs,
			List<String> startFens) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, access, allowedClients, maxEntrants, absentTimeoutMs,
				startFens, null);
	}

	/** Settings with available opponents, as before F11. */
	public TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
			Boolean ponder, Access access, List<String> allowedClients, Integer maxEntrants, Long absentTimeoutMs,
			List<String> startFens, Long overtimeMs) {
		this(name, format, initialMs, incrementMs, multiPv, ponder, access, allowedClients, maxEntrants, absentTimeoutMs,
				startFens, overtimeMs, RoundMode.AVAILABLE_OPPONENTS);
	}

	/** Whether a round starts only when the round before is done (F11); settings stored before F11 say no. */
	boolean roundByRound() {
		return roundMode == RoundMode.ROUND_BY_ROUND;
	}

	/** The overtime for interrupted games; 0 for settings stored before F06. */
	Duration overtime() {
		return Duration.ofMillis(overtimeMs == null ? 0 : overtimeMs);
	}

	/** The settings with every missing field set to its default; a name is trimmed. */
	TournamentSettings withDefaults(TournamentProperties properties) {
		Access accessOrDefault = access == null ? Access.OPEN : access;
		return new TournamentSettings(name == null ? null : name.strip(), format == null ? Format.ROUND_ROBIN : format,
				initialMs == null ? 60_000L : initialMs, incrementMs == null ? 1_000L : incrementMs,
				multiPv == null ? 1 : multiPv, ponder != null && ponder, accessOrDefault,
				accessOrDefault == Access.OPEN ? List.of()
						: allowedClients.stream().map(String::strip).filter(client -> !client.isEmpty()).distinct().toList(),
				maxEntrants, absentTimeoutMs == null ? properties.defaultAbsentTimeout().toMillis() : absentTimeoutMs,
				startFens.stream().map(String::strip).filter(fen -> !fen.isEmpty()).toList(),
				overtimeMs == null ? 0L : overtimeMs, roundMode == null ? RoundMode.ROUND_BY_ROUND : roundMode);
	}

	/** The first problem of settings with defaults, if any. */
	Optional<Failure> problem(TournamentProperties properties) {
		List<Failure> problems = new ArrayList<>();
		if (name == null || name.isEmpty() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
			problems.add(Failure.invalid("name", "between 1 and " + MAX_NAME + " printable characters"));
		}
		if (initialMs < MIN_INITIAL_MS || initialMs > MAX_INITIAL_MS) {
			problems.add(Failure.invalid("initialMs", "between 1 s and 6 h"));
		}
		if (incrementMs < 0 || incrementMs > MAX_INCREMENT_MS) {
			problems.add(Failure.invalid("incrementMs", "between 0 and 60 s"));
		}
		if (multiPv < 1 || multiPv > GameSetup.MAX_MULTI_PV) {
			problems.add(Failure.invalid("multiPv", "between 1 and " + GameSetup.MAX_MULTI_PV));
		}
		if (maxEntrants != null && (maxEntrants < 2 || maxEntrants > properties.maxEntrants())) {
			problems.add(Failure.invalid("maxEntrants", "between 2 and " + properties.maxEntrants()));
		}
		if (absentTimeoutMs < MIN_ABSENT_MS || absentTimeoutMs > MAX_ABSENT_MS) {
			problems.add(Failure.invalid("absentTimeoutMs", "between 1 min and 24 h"));
		}
		if (overtimeMs < 0 || overtimeMs > MAX_OVERTIME_MS) {
			problems.add(Failure.invalid("overtimeMs", "between 0 and 7 days"));
		}
		if (allowedClients.stream().anyMatch(client -> client.length() > 100)) {
			problems.add(Failure.invalid("allowedClients", "names of at most 100 characters"));
		}
		if (startFens.size() > MAX_START_FENS) {
			problems.add(Failure.invalid("startFens", "at most " + MAX_START_FENS + " positions"));
		}
		for (String fen : startFens) {
			if (!playable(fen)) {
				problems.add(Failure.invalid("startFens", "not a legal position with moves to play: " + fen));
				break;
			}
		}
		return problems.stream().findFirst();
	}

	TimeControl timeControl() {
		return new TimeControl(initialMs, incrementMs);
	}

	/** The start position of a round, from 1. */
	String startFen(int round) {
		return startFens.isEmpty() ? Notation.START_FEN : startFens.get((round - 1) % startFens.size());
	}

	/** A FEN with one king per side, the side not to move not in check, and at least one legal move. */
	static boolean playable(String fen) {
		if (!Notation.isFen(fen)) {
			return false;
		}
		try {
			var board = new Board();
			board.loadFromFen(fen);
			if (Long.bitCount(board.getBitboard(Piece.WHITE_KING)) != 1
					|| Long.bitCount(board.getBitboard(Piece.BLACK_KING)) != 1) {
				return false;
			}
			var other = new Board();
			other.loadFromFen(flipSide(fen));
			return !other.isKingAttacked() && !board.legalMoves().isEmpty();
		}
		catch (RuntimeException e) {
			return false;
		}
	}

	private static String flipSide(String fen) {
		String[] fields = fen.strip().split("\\s+");
		fields[1] = fields[1].equals("w") ? "b" : "w";
		if (fields.length > 3) {
			fields[3] = "-";
		}
		return String.join(" ", fields);
	}
}
