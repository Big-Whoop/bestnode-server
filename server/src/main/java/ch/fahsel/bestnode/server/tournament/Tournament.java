package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * A tournament: its settings, status, entries and schedule. Immutable; every change makes a new one.
 *
 * @param id the tournament
 * @param settings its settings, with defaults
 * @param status where it is
 * @param createdAt when it was created
 * @param startedAt when it started, or {@code null}
 * @param endedAt when it finished or was cancelled, or {@code null}
 * @param entries the entries in the order they entered
 * @param pairings the schedule in playing order, empty before the start
 */
public record Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
		Instant startedAt, Instant endedAt, List<Entry> entries, List<Pairing> pairings) {

	static final Comparator<Pairing> PLAYING_ORDER = Comparator.comparingInt(Pairing::round)
		.thenComparingInt(Pairing::board)
		.thenComparingInt(Pairing::game);

	public Tournament {
		entries = entries.stream().sorted(Comparator.comparingInt(Entry::number)).toList();
		pairings = pairings.stream().sorted(PLAYING_ORDER).toList();
	}

	/** The entry of an entrant ({@link Entry#id()}). */
	Optional<Entry> entry(String entrant) {
		return entries.stream().filter(entry -> entry.id().equals(entrant)).findFirst();
	}

	/** The active entries of one client. */
	List<Entry> activeEntriesOf(String client) {
		return entries.stream().filter(entry -> entry.active() && entry.client().equals(client)).toList();
	}

	List<Entry> activeEntries() {
		return entries.stream().filter(Entry::active).toList();
	}

	Tournament withSettings(TournamentSettings newSettings) {
		return new Tournament(id, newSettings, status, createdAt, startedAt, endedAt, entries, pairings);
	}

	Tournament withStatus(TournamentStatus newStatus, Instant started, Instant ended) {
		return new Tournament(id, settings, newStatus, createdAt, started, ended, entries, pairings);
	}

	Tournament withEntries(List<Entry> newEntries) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, newEntries, pairings);
	}

	Tournament withPairings(List<Pairing> newPairings) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, newPairings);
	}

	Tournament withEntry(String entrant, UnaryOperator<Entry> change) {
		return withEntries(entries.stream().map(entry -> entry.id().equals(entrant) ? change.apply(entry) : entry).toList());
	}

	Tournament withPairing(Pairing changed) {
		return withPairings(pairings.stream().map(pairing -> pairing.key().equals(changed.key()) ? changed : pairing).toList());
	}

	/** Whether the entrant still has games to play here. */
	boolean hasGamesFor(String entrant) {
		return pairings.stream().anyMatch(pairing -> pairing.involves(entrant) && open(pairing));
	}

	/** Whether every game is played, forfeited or a bye. */
	boolean complete() {
		return pairings.stream().noneMatch(Tournament::open);
	}

	/**
	 * Whether the only games left are interrupted ones that wait for a resume (F06): then the tournament's overtime
	 * runs. In round by round mode only the games of the released round count (F11).
	 */
	boolean onlyAwaitingResume() {
		List<Pairing> left = pairings.stream().filter(Tournament::open).filter(this::released).toList();
		return !left.isEmpty() && left.stream().allMatch(Pairing::awaitingResume);
	}

	/**
	 * Whether a pairing's round may be played (F11): with available opponents every round, round by round only the
	 * lowest round with a game still to be played.
	 */
	boolean released(Pairing pairing) {
		return !settings.roundByRound() || pairing.round() <= releasedRound();
	}

	/** The lowest round with a game still to be played, or 0 when every game is done. */
	int releasedRound() {
		return pairings.stream().filter(Tournament::open).mapToInt(Pairing::round).min().orElse(0);
	}

	/** A game still to be played: pending, playing or interrupted. */
	private static boolean open(Pairing pairing) {
		return pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.PLAYING
				|| pairing.status() == Pairing.Status.INTERRUPTED;
	}
}
