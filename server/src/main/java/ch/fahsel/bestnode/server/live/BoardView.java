package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Score;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.Opening;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A running game as a mini board of the live boards (F26): what the board shows and what its filters and sorts need.
 *
 * @param id the game
 * @param tournamentId its tournament, or {@code null}
 * @param tournament the tournament's name, or {@code null}
 * @param round the round as in the game's header
 * @param variant standard or Chess960
 * @param opening the opening from a book (F19), without its moves, or {@code null}
 * @param timeControl the time control, White's with time odds (F35)
 * @param blackTimeControl Black's time control when time odds make it differ, otherwise {@code null} (F35)
 * @param startedAt when the game started
 * @param white White's side
 * @param black Black's side
 * @param fen the position now
 * @param lastMove the last move in UCI notation, or {@code null}
 * @param moves the half-moves played
 * @param clocks the clocks now
 * @param lines the side to move's lines of rank 1 to 3, by rank
 * @param eval the side to move's best score from White's view, or {@code null}
 * @param state whether it is played, waits for a client, or has ended
 * @param end how it ended, or {@code null}
 * @param dfrc White's and Black's Chess960 numbers of a DFRC start position, such as {@code 518/312} (F39);
 *        {@code null} for any other start
 */
public record BoardView(UUID id, UUID tournamentId, String tournament, String round, Variant variant, BoardOpening opening,
		TimeControl timeControl, TimeControl blackTimeControl, Instant startedAt, BoardSide white, BoardSide black, String fen, String lastMove,
		int moves, Clocks clocks, List<BoardLine> lines, Score eval, BoardState state, BoardEnd end,
		String dfrc) {

	public BoardView {
		lines = List.copyOf(lines);
	}

	/** The state of a board. */
	public enum BoardState {

		/** The side to move is thinking. */
		@JsonProperty("playing")
		PLAYING,

		/** A side's client is away (F12). */
		@JsonProperty("waiting")
		WAITING,

		/** Held by an admin pause (F24); not sent before F24 is built. */
		@JsonProperty("paused")
		PAUSED,

		/** The game ended. */
		@JsonProperty("ended")
		ENDED
	}

	/**
	 * One side of a board.
	 *
	 * @param client the client, {@code user/machine}
	 * @param engine the engine's key in the client
	 * @param idName the engine's {@code id name}, or {@code null}
	 * @param displayName the name it is shown under (F23)
	 * @param elo its Elo estimate in the tournament now (F18), or {@code null}
	 * @param eloError half the width of the estimate's 95 % interval, or {@code null}
	 * @param load the engines its machine runs now (F20), or {@code null}
	 */
	public record BoardSide(String client, String engine, String idName, String displayName, Double elo,
			Double eloError, Integer load) {
	}

	/**
	 * A line on a board: its first move and its score.
	 *
	 * @param rank the MultiPV rank
	 * @param move the first move in UCI notation
	 * @param score the score from the view of the side to move, or {@code null}
	 */
	public record BoardLine(int rank, String move, Score score) {
	}

	/**
	 * The opening a game started from (F19).
	 *
	 * @param book the book's name
	 * @param number the opening's number in the book
	 * @param name the opening's name, or {@code null}
	 */
	public record BoardOpening(String book, int number, String name) {

		static BoardOpening of(Opening opening) {
			return opening == null ? null : new BoardOpening(opening.book(), opening.number(), opening.name());
		}
	}

	/**
	 * How a game ended.
	 *
	 * @param result the result, or {@code null} when it is not counted (an interrupted game)
	 * @param termination how
	 * @param reason in words
	 */
	public record BoardEnd(Result result, Termination termination, String reason) {
	}
}
