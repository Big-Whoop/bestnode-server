package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.server.account.Account;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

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
 * @param ownerId the user who created it, or {@code null} for one from before F05 or from yolo mode, which only
 *        admins change
 * @param owner the owner's username, or {@code null}
 * @param requests the users' requests for one more slot, while registering (F05)
 * @param fillers the engines their users offer for free open slots at the start, while registering (F30)
 * @param queuedAt when it was queued to start after its owner's running tournament, or {@code null} (F33)
 * @param queueRefusal why its start from the queue was refused, or {@code null} (F33)
 * @param seriesId the series it is an occurrence of, or {@code null} (F34)
 * @param note why it was cancelled before its start, or {@code null} (F34)
 * @param positions the start position of each position number of a Swiss, from 1, kept from its start until its
 *        rounds are paired (F36); empty in every other format
 */
public record Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
		Instant startedAt, Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
		List<SlotRequest> requests, List<Filler> fillers, Instant queuedAt, QueueRefusal queueRefusal, UUID seriesId,
		String note, List<StartPosition> positions, UUID rotationId) {

	/** A tournament outside a rotation, as before F52. */
	public Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt,
			Instant startedAt, Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
			List<SlotRequest> requests, List<Filler> fillers, Instant queuedAt, QueueRefusal queueRefusal, UUID seriesId,
			String note, List<StartPosition> positions) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests, fillers,
				queuedAt, queueRefusal, seriesId, note, positions, null);
	}

	/** Why a start from the queue was refused, and when (F33). */
	public record QueueRefusal(Instant at, String reason) {
	}

	/** A tournament without kept positions, as before F36. */
	Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt, Instant startedAt,
			Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
			List<SlotRequest> requests, List<Filler> fillers, Instant queuedAt, QueueRefusal queueRefusal, UUID seriesId,
			String note) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests, fillers,
				queuedAt, queueRefusal, seriesId, note, List.of());
	}

	/** A tournament of no series, as before F34. */
	Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt, Instant startedAt,
			Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
			List<SlotRequest> requests, List<Filler> fillers, Instant queuedAt, QueueRefusal queueRefusal) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests, fillers,
				queuedAt, queueRefusal, null, null);
	}

	/** A tournament that is not queued, as before F33. */
	Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt, Instant startedAt,
			Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
			List<SlotRequest> requests, List<Filler> fillers) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests, fillers,
				null, null);
	}

	/** A tournament without fillers, as before F30. */
	Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt, Instant startedAt,
			Instant endedAt, List<Entry> entries, List<Pairing> pairings, UUID ownerId, String owner,
			List<SlotRequest> requests) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests, List.of());
	}

	/** A tournament without owner and requests, as before F05. */
	Tournament(UUID id, TournamentSettings settings, TournamentStatus status, Instant createdAt, Instant startedAt,
			Instant endedAt, List<Entry> entries, List<Pairing> pairings) {
		this(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, null, null, List.of());
	}

	static final Comparator<Pairing> PLAYING_ORDER = Comparator.comparingInt(Pairing::round)
		.thenComparingInt(Pairing::board)
		.thenComparingInt(Pairing::game);

	public Tournament {
		entries = entries.stream().sorted(Comparator.comparingInt(Entry::number)).toList();
		pairings = pairings.stream().sorted(PLAYING_ORDER).toList();
		requests = requests == null ? List.of() : List.copyOf(requests);
		fillers = fillers == null ? List.of() : List.copyOf(fillers);
		positions = positions == null ? List.of() : List.copyOf(positions);
	}

	/** Whether the account owns it; tournaments without an owner belong to the admins alone. */
	boolean ownedBy(Account account) {
		return account != null && ownerId != null && ownerId.equals(account.id());
	}

	/** Whether the account may change, start, cancel and delete it: its owner or an admin. */
	boolean managedBy(Account account) {
		return account != null && (account.admin() || ownedBy(account));
	}

	/** Whether the user has an engine entered, or is invited to a user slot. */
	boolean participant(String username) {
		return entries.stream().anyMatch(entry -> username.equals(entry.user()))
				|| settings.slots().stream().anyMatch(slot -> username.equals(slot.user()));
	}

	/** Whether the user has a slot: a user slot they are invited to, or an open slot they took. */
	boolean hasSlot(String username) {
		return settings.slots().stream().anyMatch(slot -> username.equals(slot.user()))
				|| entries.stream().anyMatch(entry -> entry.open() && username.equals(entry.user()));
	}

	/** The active entry that fills a slot, by the slot's id. */
	Optional<Entry> filling(String slotId) {
		return entries.stream().filter(entry -> slotId.equals(entry.slot())).findFirst();
	}

	/**
	 * The entrants ({@link Entry#id()}) that are challengers of a gauntlet (F17): those in a slot marked as one. An open
	 * slot, an unmarked slot and a round robin have none.
	 */
	Set<String> challengers() {
		if (!settings.gauntlet()) {
			return Set.of();
		}
		return entries.stream()
			.filter(entry -> entry.slot() != null && settings.slot(entry.slot()).map(Slot::isChallenger).orElse(false))
			.map(Entry::id)
			.collect(Collectors.toUnmodifiableSet());
	}

	/** The rounds of one cycle (F17), from the schedule, a Swiss's all its rounds (F36); 0 before the start. */
	int roundsPerCycle() {
		if (settings.swissFormat() && startedAt != null) {
			// a Swiss pairs round by round (F36): its rounds are fixed by the entries at the start
			return settings.swiss().roundsFor(entries.size());
		}
		return pairings.stream().mapToInt(Pairing::round).max().orElse(0) / settings.cycleCount();
	}

	/** The entries in open slots. */
	List<Entry> openEntries() {
		return entries.stream().filter(Entry::open).toList();
	}

	Tournament withRequests(List<SlotRequest> newRequests) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				newRequests, fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	Tournament withFillers(List<Filler> newFillers) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, newFillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	/** Queued since {@code at} (F33), or out of the queue when {@code at} is {@code null}; either clears a refusal. */
	Tournament withQueuedAt(Instant at) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, fillers, at, null, seriesId, note, positions, rotationId);
	}

	/** Out of the queue because its start from it was refused (F33). */
	Tournament withQueueRefusal(QueueRefusal refusal) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, fillers, null, refusal, seriesId, note, positions, rotationId);
	}

	/** Cancelled before its start (F34), with the reason. */
	Tournament cancelledUnstarted(Instant at, String reason) {
		return new Tournament(id, settings, TournamentStatus.CANCELLED, createdAt, null, at, entries, pairings, ownerId,
				owner, List.of(), List.of(), null, null, seriesId, reason, positions, rotationId);
	}

	/** An occurrence of the series (F34). */
	/** In a rotation, or in none any more for {@code null} (F52). */
	Tournament inRotation(UUID rotation) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, fillers, queuedAt, queueRefusal, seriesId, note, positions, rotation);
	}

	Tournament inSeries(UUID series) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, fillers, queuedAt, queueRefusal, series, note, positions, rotationId);
	}

	/** With another owner, or none ({@code null}): a closed owner's tournament belongs to the admins (F42). */
	Tournament withOwner(UUID newOwnerId, String newOwner) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, newOwnerId, newOwner,
				requests, fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	/** A Swiss with the start positions of its position numbers (F36). */
	Tournament withPositions(List<StartPosition> newPositions) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner,
				requests, fillers, queuedAt, queueRefusal, seriesId, note, newPositions, rotationId);
	}

	/** Whether it waits in its owner's queue (F33). */
	boolean queued() {
		return queuedAt != null;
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
		return new Tournament(id, newSettings, status, createdAt, startedAt, endedAt, entries, pairings, ownerId, owner, requests,
				fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	Tournament withStatus(TournamentStatus newStatus, Instant started, Instant ended) {
		return new Tournament(id, settings, newStatus, createdAt, started, ended, entries, pairings, ownerId, owner, requests,
				fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	Tournament withEntries(List<Entry> newEntries) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, newEntries, pairings, ownerId, owner, requests,
				fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
	}

	Tournament withPairings(List<Pairing> newPairings) {
		return new Tournament(id, settings, status, createdAt, startedAt, endedAt, entries, newPairings, ownerId, owner, requests,
				fillers, queuedAt, queueRefusal, seriesId, note, positions, rotationId);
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
	 * The released round of round by round mode (F11): the lowest round with an open pairing (pending, playing or
	 * interrupted), or 0 when every game is done.
	 */
	int releasedRound() {
		return pairings.stream().filter(Tournament::open).mapToInt(Pairing::round).min().orElse(0);
	}

	/** A game still to be played: pending, playing or interrupted. */
	private static boolean open(Pairing pairing) {
		return pairing.status() == Pairing.Status.PENDING || pairing.status() == Pairing.Status.PLAYING
				|| pairing.status() == Pairing.Status.INTERRUPTED;
	}
}
