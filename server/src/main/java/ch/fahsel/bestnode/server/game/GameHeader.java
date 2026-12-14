package ch.fahsel.bestnode.server.game;

import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.Variant;
import java.time.Instant;
import java.util.UUID;

/**
 * What a game is, for spectators: the same for a running and a stored game.
 *
 * @param id the game
 * @param tournamentId the game's tournament, or {@code null}
 * @param event the tournament's name, or {@code null}
 * @param round the round label, such as {@code 3.2.1}
 * @param white the engine with white
 * @param black the engine with black
 * @param startFen the start position
 * @param timeControl the clock
 * @param startedAt when the game was assigned
 * @param whiteStartMs white's clock at the start of a replacement game, else {@code null} (F06)
 * @param blackStartMs black's clock at the start of a replacement game, else {@code null}
 * @param continues the interrupted part a replacement game continues, else {@code null}
 * @param variant the rules the game is played under (F14)
 * @param adjudication the adjudication rules (F15), {@code null} when none is on
 * @param opening the opening from a book (F19), or {@code null}
 * @param playStartedAt when the first clock started, which the game's duration counts from; {@code null} before, and
 *        for games stored before it was kept
 */
public record GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
		String startFen, TimeControl timeControl, Instant startedAt, Long whiteStartMs, Long blackStartMs,
		UUID continues, Variant variant, Adjudication adjudication, Opening opening, Instant playStartedAt) {

	public GameHeader {
		variant = Variant.orStandard(variant);
		adjudication = adjudication == null || adjudication.none() ? null : adjudication;
	}

	/** A header of a game whose first clock has not started. */
	public GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
			String startFen, TimeControl timeControl, Instant startedAt, Long whiteStartMs, Long blackStartMs,
			UUID continues, Variant variant, Adjudication adjudication, Opening opening) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, startedAt, whiteStartMs, blackStartMs,
				continues, variant, adjudication, opening, null);
	}

	/** A header of a game without an opening from a book, as every game before F19. */
	public GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
			String startFen, TimeControl timeControl, Instant startedAt, Long whiteStartMs, Long blackStartMs,
			UUID continues, Variant variant, Adjudication adjudication) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, startedAt, whiteStartMs, blackStartMs,
				continues, variant, adjudication, null);
	}

	/** A header of a game without adjudication, as every game before F15. */
	public GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
			String startFen, TimeControl timeControl, Instant startedAt, Long whiteStartMs, Long blackStartMs,
			UUID continues, Variant variant) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, startedAt, whiteStartMs, blackStartMs,
				continues, variant, null);
	}

	/** A header of a game whose clocks start at the time control's initial time. */
	public GameHeader(UUID id, UUID tournamentId, String event, String round, Competitor white, Competitor black,
			String startFen, TimeControl timeControl, Instant startedAt) {
		this(id, tournamentId, event, round, white, black, startFen, timeControl, startedAt, null, null, null,
				Variant.STANDARD);
	}

	/** A header of a game outside a tournament. */
	public GameHeader(UUID id, int round, Competitor white, Competitor black, String startFen, TimeControl timeControl,
			Instant startedAt) {
		this(id, null, null, Integer.toString(round), white, black, startFen, timeControl, startedAt);
	}

	static GameHeader of(GameSetup setup, Instant startedAt) {
		return new GameHeader(setup.id(), setup.tournamentId(), setup.event(), setup.round(),
				Competitor.of(setup.white()), Competitor.of(setup.black()), setup.startFen(), setup.timeControl(),
				startedAt, setup.whiteStartMs(), setup.blackStartMs(), setup.continues(), setup.variant(),
				setup.adjudication(), setup.opening());
	}

	/** The same header, the first clock started at {@code at}. */
	public GameHeader withPlayStartedAt(Instant at) {
		return new GameHeader(id, tournamentId, event, round, white, black, startFen, timeControl, startedAt,
				whiteStartMs, blackStartMs, continues, variant, adjudication, opening, at);
	}
}
