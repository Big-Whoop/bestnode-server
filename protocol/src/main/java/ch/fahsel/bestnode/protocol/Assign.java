package ch.fahsel.bestnode.protocol;

import java.util.UUID;

/**
 * The server assigns one side of a game to one of the client's engines. The client answers {@code ready}.
 *
 * @param gameId the game
 * @param color the side the engine plays
 * @param engine the engine, by its name in the client's configuration
 * @param startFen the position the game starts from
 * @param timeControl the clock
 * @param opponent the opponent's display name
 * @param multiPv the number of lines the engine is to search, 1 to 8; {@code null} means 1 (since 0.3)
 * @param ponder whether the engine ponders on the opponent's time; {@code null} means no (since 0.3)
 * @param tournament the tournament's name, for logs, or {@code null} (since 0.3)
 * @param round the game's round label such as {@code 3.2.1}, or {@code null} (since 0.3)
 * @param whiteMs white's clock at the start when it differs from {@code timeControl.initialMs}, as in a replacement
 *        game that continues an interrupted one, or {@code null} (since 0.6)
 * @param blackMs black's clock at the start likewise, or {@code null} (since 0.6)
 * @param variant the rules of the game; {@code null} means standard (since 0.8, F14)
 * @param autoJoined whether the engine's entry joined the tournament by itself, so that the game counts against the
 *        client's auto-join share; {@code null} means no (since 0.13, F22)
 * @param blackTimeControl black's clock when it differs from {@code timeControl}, which is then white's (odds), else
 *        {@code null} (since 0.16, F35)
 */
public record Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl,
		String opponent, Integer multiPv, Boolean ponder, String tournament, String round, Long whiteMs, Long blackMs,
		Variant variant, Boolean autoJoined, TimeControl blackTimeControl) implements SeatMessage {

	/** A game with the same clock for both sides, as before 0.16. */
	public Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl,
			String opponent, Integer multiPv, Boolean ponder, String tournament, String round, Long whiteMs, Long blackMs,
			Variant variant, Boolean autoJoined) {
		this(gameId, color, engine, startFen, timeControl, opponent, multiPv, ponder, tournament, round, whiteMs,
				blackMs, variant, autoJoined, null);
	}

	/** The clock of {@code side}. */
	public TimeControl timeControl(Color side) {
		return side == Color.BLACK && blackTimeControl != null ? blackTimeControl : timeControl;
	}

	/** A game of an entry made by hand, as before 0.13. */
	public Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl,
			String opponent, Integer multiPv, Boolean ponder, String tournament, String round, Long whiteMs, Long blackMs,
			Variant variant) {
		this(gameId, color, engine, startFen, timeControl, opponent, multiPv, ponder, tournament, round, whiteMs,
				blackMs, variant, null);
	}

	/** A standard game, as before 0.8. */
	public Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl, String opponent,
			Integer multiPv, Boolean ponder, String tournament, String round, Long whiteMs, Long blackMs) {
		this(gameId, color, engine, startFen, timeControl, opponent, multiPv, ponder, tournament, round, whiteMs,
				blackMs, null);
	}

	/** An assignment whose clocks both start at {@code timeControl.initialMs}. */
	public Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl, String opponent,
			Integer multiPv, Boolean ponder, String tournament, String round) {
		this(gameId, color, engine, startFen, timeControl, opponent, multiPv, ponder, tournament, round, null, null,
				null);
	}

	/** An assignment without tournament settings: MultiPV 1, no pondering. */
	public Assign(UUID gameId, Color color, String engine, String startFen, TimeControl timeControl, String opponent) {
		this(gameId, color, engine, startFen, timeControl, opponent, null, null, null, null, null, null, null);
	}

	/** The number of lines to search: {@link #multiPv()}, or 1. */
	public int lines() {
		return multiPv == null ? 1 : multiPv;
	}

	/** Whether to ponder: {@link #ponder()}, or false. */
	public boolean pondering() {
		return Boolean.TRUE.equals(ponder);
	}

	/** Whether the game counts against the auto-join share: {@link #autoJoined()}, or false. */
	public boolean joinedByItself() {
		return Boolean.TRUE.equals(autoJoined);
	}

	/** The rules of the game: {@link #variant()}, or standard. */
	public Variant rules() {
		return Variant.orStandard(variant);
	}
}
