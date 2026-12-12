package ch.fahsel.bestnode.server.tournament;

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
 * @param startFen the start position
 * @param status where the game is
 * @param outcome the score once played or forfeited, else {@code null}
 * @param termination how a played game ended, else {@code null}
 * @param gameId the game while it is played and after, else {@code null}
 */
public record Pairing(int round, int board, int game, String white, String black, String startFen, Status status,
		Outcome outcome, String termination, UUID gameId) {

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
				startFen, status, outcome, termination, gameId);
	}

	boolean bye() {
		return white == null || black == null;
	}

	Pairing with(Status newStatus, Outcome newOutcome, String newTermination, UUID newGameId) {
		return new Pairing(round, board, game, white, black, startFen, newStatus, newOutcome, newTermination,
				newGameId);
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
		ABORTED("aborted");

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
