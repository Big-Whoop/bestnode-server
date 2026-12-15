package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.game.Opening;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One game of a tournament's schedule, played or not.
 *
 * @param round the round, from 1
 * @param board the board in the round, from 1
 * @param game the game of the pairing: 1, or 2 in a double round robin
 * @param white the entrant ({@link Entry#id()}) with white, or {@code null} for the bye
 * @param black the entrant with black, or {@code null} for the bye
 * @param startFen the start position; {@code null} where it is shown while a drawn Chess960 position is secret
 * @param status where the game is
 * @param outcome the score once played or forfeited, else {@code null}
 * @param termination how a played game ended, else {@code null}
 * @param gameId the game while it is played and after; while it is interrupted, its last interrupted part, if
 *        that was stored; else {@code null}
 * @param resume where an interrupted game continues, while it is interrupted (F06), else {@code null}
 * @param opening the opening from the tournament's book (F19), else {@code null}; {@code null} too where it is shown
 *        while it is secret
 */
public record Pairing(int round, int board, int game, String white, String black, String startFen, Status status,
		Outcome outcome, String termination, UUID gameId, Resume resume, Opening opening) {

	/** A pairing without an opening from a book. */
	public Pairing(int round, int board, int game, String white, String black, String startFen, Status status,
			Outcome outcome, String termination, UUID gameId, Resume resume) {
		this(round, board, game, white, black, startFen, status, outcome, termination, gameId, resume, null);
	}

	/** A pairing that is not interrupted. */
	public Pairing(int round, int board, int game, String white, String black, String startFen, Status status,
			Outcome outcome, String termination, UUID gameId) {
		this(round, board, game, white, black, startFen, status, outcome, termination, gameId, null);
	}

	/** The PGN round label: {@code round.board.game}. */
	public String label() {
		return round + "." + board + "." + game;
	}

	boolean involves(String entrant) {
		return entrant.equals(white) || entrant.equals(black);
	}

	/** The same pairing with an entrant renamed, when an entry from before F09 is bound to its engine. */
	Pairing renamed(String from, String to) {
		return new Pairing(round, board, game, from.equals(white) ? to : white, from.equals(black) ? to : black,
				startFen, status, outcome, termination, gameId,
				resume == null || !from.equals(resume.by()) ? resume : resume.by(to), opening);
	}

	/** The same pairing without its start position and opening, while they are secret (F14, F19). */
	Pairing withoutStartFen() {
		return new Pairing(round, board, game, white, black, null, status, outcome, termination, gameId, resume, null);
	}

	/** The pairing's encounter: its round and board, which both games of a double round robin share (F19). */
	Encounter encounter() {
		return new Encounter(round, board);
	}

	record Encounter(int round, int board) {
	}

	boolean bye() {
		return white == null || black == null;
	}

	/**
	 * The pairing in another state. An interrupted pairing keeps its {@link #resume()} while its replacement game is
	 * played, so that a replacement game that does not count or is lost in a crash starts from the position again;
	 * every other state drops it.
	 */
	Pairing with(Status newStatus, Outcome newOutcome, String newTermination, UUID newGameId) {
		return new Pairing(round, board, game, white, black, startFen, newStatus, newOutcome, newTermination,
				newGameId, newStatus == Status.INTERRUPTED || newStatus == Status.PLAYING ? resume : null, opening);
	}

	/** Whether the game being played is a replacement game, which continues from {@link #resume()} (F06). */
	boolean replacing() {
		return status == Status.PLAYING && resume != null;
	}

	/** The pairing interrupted: to be continued from {@code from}, by a replacement game. */
	Pairing interrupted(UUID part, Resume from) {
		return new Pairing(round, board, game, white, black, startFen, Status.INTERRUPTED, null, null, part, from,
				opening);
	}

	/** Whether the pairing is interrupted and is to be continued now. */
	boolean resumable() {
		return status == Status.INTERRUPTED && resume != null && resume.ready();
	}

	/** Whether the pairing is interrupted and waits for a resume. */
	boolean awaitingResume() {
		return status == Status.INTERRUPTED && (resume == null || !resume.ready());
	}

	/**
	 * Where an interrupted pairing continues (F06): a replacement game from the position and the clocks before the
	 * interrupted half-move.
	 *
	 * @param fen the position to continue from
	 * @param whiteMs white's clock to continue with
	 * @param blackMs black's clock to continue with
	 * @param by the entrant whose client interrupted the game, or {@code null} when the server did
	 * @param reason why the game was interrupted, in words
	 * @param ready whether the replacement game is to be played: at once after a server interruption, after a resume
	 *        after a client's
	 * @param whiteClockMoves the clock moves white had played, for its stages (F35); {@code null} where not known
	 * @param blackClockMoves black's likewise
	 */
	public record Resume(String fen, long whiteMs, long blackMs, String by, String reason, boolean ready,
			Integer whiteClockMoves, Integer blackClockMoves) {

		/** A resume without the clock moves, as before F35. */
		public Resume(String fen, long whiteMs, long blackMs, String by, String reason, boolean ready) {
			this(fen, whiteMs, blackMs, by, reason, ready, null, null);
		}

		Resume by(String entrant) {
			return new Resume(fen, whiteMs, blackMs, entrant, reason, ready, whiteClockMoves, blackClockMoves);
		}

		Resume resumed() {
			return new Resume(fen, whiteMs, blackMs, by, reason, true, whiteClockMoves, blackClockMoves);
		}
	}

	/** The key of a pairing within its tournament. */
	Key key() {
		return new Key(round, board, game);
	}

	record Key(int round, int board, int game) {
	}

	/** Where a scheduled game is. */
	public enum Status {

		@JsonProperty("pending")
		PENDING("pending"),

		@JsonProperty("playing")
		PLAYING("playing"),

		@JsonProperty("played")
		PLAYED("played"),

		@JsonProperty("forfeit")
		FORFEIT("forfeit"),

		@JsonProperty("bye")
		BYE("bye"),

		@JsonProperty("aborted")
		ABORTED("aborted"),

		/** Stopped by an interruption and continued by a replacement game (F06). */
		@JsonProperty("interrupted")
		INTERRUPTED("interrupted");

		private final String value;

		Status(String value) {
			this.value = value;
		}

		/** The value in JSON and in the database. */
		public String value() {
			return value;
		}

		static Status of(String value) {
			for (Status status : values()) {
				if (status.value.equals(value)) {
					return status;
				}
			}
			throw new IllegalStateException("unknown pairing status in the database: " + value);
		}
	}
}
