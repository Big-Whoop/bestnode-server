package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What the director carries out after one input to {@link Tournaments}: the reply, the writes in order, the
 * games to start or abort, the timers and the events. Collected while the input is handled.
 */
final class Effects {

	private Object reply;

	private Failure failure;

	final List<Write> writes = new ArrayList<>();

	final List<Launch> launches = new ArrayList<>();

	final List<AbortGame> aborts = new ArrayList<>();

	final List<Timer> timers = new ArrayList<>();

	final List<Overtime> overtimes = new ArrayList<>();

	final List<TournamentEvent> events = new ArrayList<>();

	Effects reply(Object value) {
		this.reply = value;
		return this;
	}

	Effects fail(Failure why) {
		this.failure = why;
		return this;
	}

	Object reply() {
		return reply;
	}

	Failure failure() {
		return failure;
	}

	/** A change to store. */
	sealed interface Write {
	}

	/** The tournament's row: settings, status and times. */
	record SaveTournament(Tournament tournament) implements Write {
	}

	/** One entry. */
	record SaveEntry(UUID tournamentId, Entry entry) implements Write {
	}

	/** An entry removed before the start, by its entrant. */
	record DeleteEntry(UUID tournamentId, String entrant) implements Write {
	}

	/**
	 * An entry from before F09 bound to its engine: its entrant changes, in the entry and in the pairings.
	 *
	 * @param tournamentId the tournament
	 * @param formerEntrant the entrant it had, the client's name
	 * @param entry the entry with its engine
	 */
	record BindEntry(UUID tournamentId, String formerEntrant, Entry entry) implements Write {
	}

	/** Pairings, new or changed. */
	record SavePairings(UUID tournamentId, List<Pairing> pairings) implements Write {
	}

	/** A finished game that counts, with its tournament. */
	record SaveGame(FinishedGame game) implements Write {
	}

	/** The rows of a game written while it was played, once it has ended (F06). */
	record ForgetRunningGame(UUID gameId) implements Write {
	}

	/** A tournament deleted before the start, with its entries. */
	record DeleteTournament(UUID tournamentId) implements Write {
	}

	/** A game to play. */
	record Launch(GameSetup setup) {
	}

	/** A running game to stop. */
	record AbortGame(UUID gameId, GameRunner.Abort abort) {
	}

	/**
	 * A check of an entry's absence after {@code delay}.
	 *
	 * @param delay how long from now
	 * @param tournamentId the tournament
	 * @param entrant the entry ({@link Entry#id()})
	 * @param since when its absence began
	 */
	record Timer(Duration delay, UUID tournamentId, String entrant, Instant since) {
	}

	/**
	 * The end of a tournament's overtime after {@code delay} (F06): the interrupted games that still wait for a
	 * resume are forfeited then, if nothing else changed since.
	 *
	 * @param delay how long from now
	 * @param tournamentId the tournament
	 * @param since when the overtime began
	 */
	record Overtime(Duration delay, UUID tournamentId, Instant since) {
	}
}
