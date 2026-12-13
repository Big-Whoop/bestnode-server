package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.server.game.GameSetup;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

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
 * @param visibility who may see it, its games and their streams (F05); {@code public} by default
 * @param slots the owner's engines and the invited users (F05)
 * @param openSlots how many slots any confirmed user may fill, one engine each (F05); 0 by default
 * @param startFens the start positions by round, empty for the standard one
 * @param roundMode when the games of a round may start (F11); {@code null} in settings stored before F11, which
 *        play with available opponents
 *        <p>
 *        Settings stored before F12 also carry {@code absentTimeoutMs} and {@code overtimeMs}; they are read and
 *        ignored, since being away costs an entry nothing but its clock. Settings stored before F05 carry
 *        {@code access}, {@code allowedClients} and {@code maxEntrants}, which slots replaced; they are dropped.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TournamentSettings(String name, Format format, Long initialMs, Long incrementMs, Integer multiPv,
		Boolean ponder, Visibility visibility, List<Slot> slots, Integer openSlots, List<String> startFens,
		RoundMode roundMode) {

	static final int MAX_NAME = 80;

	static final long MIN_INITIAL_MS = 1_000;

	static final long MAX_INITIAL_MS = 6 * 3_600_000L;

	static final long MAX_INCREMENT_MS = 60_000;

	static final int MAX_START_FENS = 100;

	public TournamentSettings {
		slots = slots == null ? List.of() : slots.stream().filter(Objects::nonNull).toList();
		startFens = startFens == null ? List.of() : List.copyOf(startFens);
	}

	/** Whether a round starts only when the round before is done (F11); settings stored before F11 say no. */
	boolean roundByRound() {
		return roundMode == RoundMode.ROUND_BY_ROUND;
	}

	/** The settings with every missing field set to its default; a name and usernames are trimmed. */
	TournamentSettings withDefaults(TournamentProperties properties) {
		return new TournamentSettings(name == null ? null : name.strip(), format == null ? Format.ROUND_ROBIN : format,
				initialMs == null ? 60_000L : initialMs, incrementMs == null ? 1_000L : incrementMs,
				multiPv == null ? 1 : multiPv, ponder != null && ponder, visibility == null ? Visibility.PUBLIC : visibility,
				slots.stream()
					.map(slot -> slot.user() == null ? slot : new Slot(slot.id(), slot.engine(), slot.user().strip()))
					.toList(),
				openSlots == null ? 0 : openSlots, startFens.stream().map(String::strip).filter(fen -> !fen.isEmpty()).toList(),
				roundMode == null ? RoundMode.ROUND_BY_ROUND : roundMode);
	}

	TournamentSettings withSlots(List<Slot> newSlots, int newOpenSlots) {
		return new TournamentSettings(name, format, initialMs, incrementMs, multiPv, ponder, visibility, newSlots,
				newOpenSlots, startFens, roundMode);
	}

	/** The slot with this id. */
	Optional<Slot> slot(String id) {
		return slots.stream().filter(slot -> slot.id() != null && slot.id().equals(id)).findFirst();
	}

	/** Every slot: listed and open. */
	int totalSlots() {
		return slots.size() + openSlots;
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
		if (openSlots < 0 || openSlots > properties.maxEntrants()) {
			problems.add(Failure.invalid("openSlots", "between 0 and " + properties.maxEntrants()));
		}
		if (visibility == Visibility.PARTICIPANTS && openSlots > 0) {
			// nobody but participants may see it, so nobody else could find an open slot
			problems.add(Failure.invalid("openSlots", "a tournament only participants see has no open slots; "
					+ "let signed-in users watch it, or invite users"));
		}
		if (totalSlots() > properties.maxEntrants()) {
			problems.add(Failure.invalid("slots", "at most " + properties.maxEntrants() + " slots, open ones included"));
		}
		Set<Slot.EngineRef> engines = new HashSet<>();
		for (Slot slot : slots) {
			if (slot.forEngine() == slot.forUser()) {
				problems.add(Failure.invalid("slots", "each slot is either an engine or a user"));
				break;
			}
			if (slot.forEngine() && (slot.engine().client() == null || slot.engine().engine() == null)) {
				problems.add(Failure.invalid("slots", "an engine slot needs a client and an engine"));
				break;
			}
			if (slot.forEngine() && !engines.add(slot.engine())) {
				problems.add(Failure.invalid("slots", slot.engine().client() + "/" + slot.engine().engine() + " is listed twice"));
				break;
			}
			if (slot.forUser() && (slot.user().isEmpty() || slot.user().length() > 32)) {
				problems.add(Failure.invalid("slots", "a username of 1 to 32 characters"));
				break;
			}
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
