package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.LimitsState;
import ch.fahsel.bestnode.protocol.Maintenance;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Holding;
import ch.fahsel.bestnode.server.game.MachineLoad;
import ch.fahsel.bestnode.server.game.RunningGame;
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

	final List<Freeze> freezes = new ArrayList<>();

	final List<TournamentEvent> events = new ArrayList<>();

	/** Changes of running games' machine load, for their spectators (F20). */
	final List<GameEvent.LoadChanged> loads = new ArrayList<>();

	/** Queued tournaments whose owner runs none any more, to start in this order (F33). */
	final List<UUID> queuedStarts = new ArrayList<>();

	/** Messages about a scheduled update, for clients (F27). */
	final List<Notice> notices = new ArrayList<>();

	/** The limits in force and pending lowerings that changed, for their clients (F44). */
	final List<LimitsNotice> limitsNotices = new ArrayList<>();

	/** Whether T of the scheduled update changed, or the update ended (F27); then {@link #updateAt} holds it. */
	boolean updateTimerChanged;

	/** T of the scheduled update, {@code null} when none is scheduled any more; read only when it changed. */
	Instant updateAt;

	/** Whether the server is to stop now for its scheduled update (F27). */
	boolean updateNow;

	/** The server version that update installs (F28), or {@code null} when the operator replaces the server. */
	String updateVersion;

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

	/**
	 * Takes over what another request's effects write, launch, abort, freeze, tell and queue, so that one request can
	 * carry out several (F42: closing an account deletes tournaments); the other's reply and failure are left out.
	 */
	Effects add(Effects other) {
		writes.addAll(other.writes);
		launches.addAll(other.launches);
		aborts.addAll(other.aborts);
		freezes.addAll(other.freezes);
		events.addAll(other.events);
		loads.addAll(other.loads);
		queuedStarts.addAll(other.queuedStarts);
		notices.addAll(other.notices);
		return this;
	}

	Failure failure() {
		return failure;
	}

	/** A change to store. */
	sealed interface Write {
	}

	/** A series' row (F34). */
	record SaveSeries(Series series) implements Write {
	}

	/** A series and its due times go (F34). */
	record DeleteSeries(UUID id) implements Write {
	}

	/** A rotation's row and its members (F52). */
	record SaveRotation(Rotation rotation) implements Write {
	}

	/** What became of a due time of a series (F34). */
	record SaveDue(SeriesDue due) implements Write {
	}

	/** A skip is taken back (F34). */
	record DeleteDue(UUID seriesId, Instant due) implements Write {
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

	/** Keeps the start positions of a Swiss by position number until their rounds are paired (F36). */
	record SavePositions(UUID tournamentId, List<StartPosition> positions) implements Write {
	}

	/** Pairings, new or changed. */
	record SavePairings(UUID tournamentId, List<Pairing> pairings) implements Write {
	}

	/** A finished game that counts, with its tournament. */
	record SaveGame(FinishedGame game, MachineLoad load) implements Write {

		SaveGame(FinishedGame game) {
			this(game, MachineLoad.UNKNOWN);
		}
	}

	/** The rows of a game written while it was played, once it has ended (F06). */
	record ForgetRunningGame(UUID gameId) implements Write {
	}

	/** A tournament deleted before the start, with its entries. */
	record SaveRequest(UUID tournamentId, SlotRequest request) implements Write {
	}

	record DeleteRequest(UUID requestId) implements Write {
	}

	/** An engine offered for a free open slot at the start (F30). */
	record SaveFiller(UUID tournamentId, Filler filler) implements Write {
	}

	record DeleteFiller(UUID fillerId) implements Write {
	}

	record DeleteTournament(UUID tournamentId) implements Write {
	}

	/** Stores a pause of the site ({@code tournamentId} {@code null}) or a tournament, or removes it (F24). */
	record SavePause(UUID tournamentId, Pause pause) implements Write {
	}

	/**
	 * A game to play, whose first move waits for its followers at most {@code followWait} (ADR 0025); held after the
	 * move under way when {@code frozen} (F24); {@code restored} when it continues a game a restart found held.
	 */
	record Launch(GameSetup setup, Duration followWait, boolean frozen, RunningGame restored) {

		Launch(GameSetup setup, Duration followWait) {
			this(setup, followWait, false, null);
		}
	}

	/** Stores the server's own pause for an update, or removes it (F53). */
	record SaveHold(UpdateHold hold) implements Write {
	}

	/** Stores the scheduled update (F27). */
	record SaveUpdate(SiteUpdate update) implements Write {
	}

	/**
	 * A {@code maintenance} message for one client, or for every connected client when {@code client} is {@code null}
	 * (F27).
	 */
	record Notice(String client, Maintenance message) {
	}

	/** A {@code limitsState} for a client (F44). */
	record LimitsNotice(String client, LimitsState state) {
	}

	/** A running game is to be held after the move under way, or to go on (F24). */
	record Freeze(UUID gameId, Holding holding) {
	}

	/** A running game to stop. */
	record AbortGame(UUID gameId, GameRunner.Abort abort) {
	}
}
