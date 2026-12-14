package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * What the running games use of each client's hard limits (F22, ADR 0035), built anew for every scheduling pass.
 * <p>
 * The cost of a game on a client is the footprints of its seats there: their memory summed, their threads summed when
 * the game ponders and the larger seat's when it does not, because then the two engines take turns. Seats of entries
 * that joined by themselves count a second time against the client's auto-join share.
 * <p>
 * Every present entry of a running tournament that has no game running reserves one game's footprint on its client,
 * so that the games of other entries never take what it needs for its next game: a game starts only if it fits next
 * to all reservations but those of its own entries.
 * <p>
 * A game whose engines are free but that waits for room on its clients holds that room (ADR 0042, 0043): its cost
 * counts as if it ran, so that no later game of its tournament takes a thread it waits for, not even with the room
 * an idle entry keeps. The earliest such game of each tournament holds its room against every later game, also of
 * tournaments started after it. A game between two clients thus gets its turn once both have room, instead of
 * losing every freed thread to games within one client.
 */
final class Usage {

	private static final Footprint NOTHING = new Footprint(0, 0);

	private final Function<String, Optional<Limits>> limits;

	private final Map<String, Footprint> used = new HashMap<>();

	private final Map<String, Footprint> autoUsed = new HashMap<>();

	private final Map<String, Integer> games = new HashMap<>();

	/** What the earliest held game of each tournament would use, per client (ADR 0042); it counts for every game. */
	private final Map<String, Footprint> held = new HashMap<>();

	/** What the earliest held games' auto-joined seats would use, per client. */
	private final Map<String, Footprint> autoHeld = new HashMap<>();

	/** What the other held games would use, per tournament and client; they count for their tournament's games. */
	private final Map<UUID, Map<String, Footprint>> heldIn = new HashMap<>();

	/** What the other held games' auto-joined seats would use, per tournament and client. */
	private final Map<UUID, Map<String, Footprint>> autoHeldIn = new HashMap<>();

	/**
	 * The entries of the other held games, per tournament: their reservations stay for other tournaments and are left
	 * out only for their own, where the held games count instead.
	 */
	private final Map<UUID, Set<EntryKey>> heldEntries = new HashMap<>();

	/** The tournaments that hold room for a game in this pass. */
	private final Set<UUID> holding = new HashSet<>();

	/** The reservations of entries without a running game, per client, by entry. */
	private final Map<String, Map<EntryKey, Seat>> reserved = new HashMap<>();

	/** @param limits the limits of a connected client that reported its engines */
	Usage(Function<String, Optional<Limits>> limits) {
		this.limits = limits;
	}

	/**
	 * One seat of a game on a client.
	 *
	 * @param entry the entry that plays it
	 * @param client its client
	 * @param footprint its engine's footprint
	 * @param auto whether the entry joined by itself (F21)
	 */
	record Seat(EntryKey entry, String client, Footprint footprint, boolean auto) {
	}

	/**
	 * What the seats cost each of their clients: memory summed, threads summed with pondering and the largest seat's
	 * without.
	 */
	static Map<String, Footprint> cost(Collection<Seat> seats, boolean ponder) {
		Map<String, Footprint> cost = new LinkedHashMap<>();
		for (Seat seat : seats) {
			cost.merge(seat.client(), seat.footprint(), (one, other) -> new Footprint(
					ponder ? one.threads() + other.threads() : Math.max(one.threads(), other.threads()),
					one.memoryMb() + other.memoryMb()));
		}
		return cost;
	}

	/** Reserves one game's footprint for an entry that has no game running. */
	void reserve(Seat seat) {
		reserved.computeIfAbsent(seat.client(), client -> new HashMap<>()).put(seat.entry(), seat);
	}

	/**
	 * Whether a game with these seats fits on every client: in use + its cost + the reservations of other entries
	 * within the limits, and the same for auto-joined seats within the auto-join share. A seat of an engine that is
	 * away is left out by the caller: it costs nothing (F12).
	 */
	boolean fits(List<Seat> seats, boolean ponder) {
		Map<String, Footprint> all = cost(seats, ponder);
		Map<String, Footprint> auto = cost(seats.stream().filter(Seat::auto).toList(), ponder);
		for (var each : all.entrySet()) {
			String client = each.getKey();
			Optional<Limits> limit = limits.apply(client);
			if (limit.isEmpty()) {
				return false;
			}
			List<EntryKey> own = new ArrayList<>(seats.stream().map(Seat::entry).toList());
			if (!seats.isEmpty()) {
				own.addAll(heldEntries.getOrDefault(seats.getFirst().entry().tournamentId(), Set.of()));
			}
			Footprint others = reservedExcept(client, own, false);
			Footprint autoOthers = reservedExcept(client, own, true);
			Footprint heldThere = held(held, heldIn, seats, client);
			if (!within(used(client).plus(heldThere).plus(each.getValue()).plus(others), limit.get().all())) {
				return false;
			}
			if (auto.containsKey(client)
					&& !within(autoUsed(client).plus(held(autoHeld, autoHeldIn, seats, client)).plus(auto.get(client))
						.plus(autoOthers), limit.get().autoJoined())) {
				return false;
			}
		}
		return true;
	}

	/** Counts a game that runs or starts; its entries' reservations are now in use. */
	void add(List<Seat> seats, boolean ponder) {
		cost(seats, ponder).forEach((client, cost) -> {
			used.merge(client, cost, Footprint::plus);
			games.merge(client, 1, Integer::sum);
		});
		cost(seats.stream().filter(Seat::auto).toList(), ponder).forEach((client, cost) -> autoUsed.merge(client, cost,
				Footprint::plus));
		seats.forEach(seat -> Optional.ofNullable(reserved.get(seat.client())).ifPresent(own -> own.remove(seat.entry())));
	}

	/**
	 * What held games take on a client for a game with these seats: the earliest of every tournament, and the others
	 * of its own tournament.
	 */
	private static Footprint held(Map<String, Footprint> earliest, Map<UUID, Map<String, Footprint>> perTournament,
			List<Seat> seats, String client) {
		Footprint own = seats.isEmpty() ? NOTHING
				: perTournament.getOrDefault(seats.getFirst().entry().tournamentId(), Map.of()).getOrDefault(client,
						NOTHING);
		return earliest.getOrDefault(client, NOTHING).plus(own);
	}

	/**
	 * Holds room for a game whose engines are free but that waits for room on its clients (ADR 0043): its cost counts
	 * as if it ran, in place of its entries' reservations, so that no later game of its tournament takes what it waits
	 * for; the earliest of each tournament also against the games of other tournaments.
	 */
	void hold(UUID tournamentId, List<Seat> seats, boolean ponder) {
		// a client that has not reported its limits cannot start the game at all; it holds nothing
		if (seats.stream().anyMatch(seat -> limits.apply(seat.client()).isEmpty())) {
			return;
		}
		boolean earliest = holding.add(tournamentId);
		Map<String, Footprint> all = earliest ? held : heldIn.computeIfAbsent(tournamentId, id -> new HashMap<>());
		Map<String, Footprint> auto = earliest ? autoHeld
				: autoHeldIn.computeIfAbsent(tournamentId, id -> new HashMap<>());
		cost(seats, ponder).forEach((client, cost) -> all.merge(client, cost, Footprint::plus));
		cost(seats.stream().filter(Seat::auto).toList(), ponder).forEach((client, cost) -> auto.merge(client, cost,
				Footprint::plus));
		if (earliest) {
			seats.forEach(seat -> Optional.ofNullable(reserved.get(seat.client())).ifPresent(own -> own.remove(seat.entry())));
		}
		else {
			seats.forEach(seat -> heldEntries.computeIfAbsent(tournamentId, id -> new HashSet<>()).add(seat.entry()));
		}
	}

	/** What the client's running games use. */
	Footprint used(String client) {
		return used.getOrDefault(client, NOTHING);
	}

	/** What the client's running games of auto-joined entries use. */
	Footprint autoUsed(String client) {
		return autoUsed.getOrDefault(client, NOTHING);
	}

	/** The client's games over those counted so far: the load of its machine (F20, F22). */
	int games(String client) {
		return games.getOrDefault(client, 0);
	}

	private Footprint reservedExcept(String client, List<EntryKey> own, boolean onlyAuto) {
		return reserved.getOrDefault(client, Map.of())
			.values()
			.stream()
			.filter(seat -> !own.contains(seat.entry()) && (!onlyAuto || seat.auto()))
			.map(Seat::footprint)
			.reduce(NOTHING, Footprint::plus);
	}

	/** Whether a footprint stays within a limit in both threads and memory. */
	static boolean within(Footprint footprint, Footprint limit) {
		return footprint.threads() <= limit.threads() && footprint.memoryMb() <= limit.memoryMb();
	}

	/** How many games of one engine with this footprint fit a limit, at least 0. */
	static int gamesThatFit(Footprint footprint, Footprint limit) {
		long byThreads = limit.threads() / footprint.threads();
		long byMemory = limit.memoryMb() / footprint.memoryMb();
		return (int) Math.min(Integer.MAX_VALUE, Math.min(byThreads, byMemory));
	}

	/**
	 * Why a client cannot carry these reservations, one game's footprint per entry (F22): beyond its limits, or the
	 * auto-joined ones beyond its auto-join share.
	 *
	 * @return the reason, or empty when they fit
	 */
	static Optional<String> admission(String client, Limits limits, Collection<Seat> reservations) {
		Footprint all = reservations.stream().map(Seat::footprint).reduce(NOTHING, Footprint::plus);
		Footprint auto = reservations.stream().filter(Seat::auto).map(Seat::footprint).reduce(NOTHING, Footprint::plus);
		if (!within(all, limits.all())) {
			return Optional.of(client + " cannot carry one more game per entry: its entries need " + shown(all)
					+ ", its limits are " + shown(limits.all()));
		}
		if (!within(auto, limits.autoJoined())) {
			return Optional.of(client + " cannot carry one more game per auto-joined entry: they need " + shown(auto)
					+ ", its auto-join share is " + shown(limits.autoJoined()));
		}
		return Optional.empty();
	}

	/** A footprint as people read it: "4 threads and 4200 MB". */
	static String shown(Footprint footprint) {
		return footprint.threads() + (footprint.threads() == 1 ? " thread" : " threads") + " and " + footprint.memoryMb()
				+ " MB";
	}
}
