package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Limits.AutoJoinPick;
import ch.fahsel.bestnode.server.account.Account;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Which tournaments an engine joins by itself, and who gets the slots at the start (F21, ADR 0033). Plain functions:
 * {@link Tournaments} hands in what it knows.
 */
final class AutoJoins {

	private AutoJoins() {
	}

	/**
	 * Why an engine's criteria do not fit a tournament, or empty when they do. The capability check, the client's
	 * limits and the slots are checked elsewhere.
	 *
	 * @param criteria the engine's criteria
	 * @param settings the tournament's settings
	 * @param owner the tournament owner's username, or {@code null}
	 */
	static Optional<String> mismatch(AutoJoin criteria, TournamentSettings settings, String owner) {
		if (criteria.variants() != null && !criteria.variants().contains(settings.variant())) {
			return Optional.of("not a variant it plays");
		}
		if (!criteria.fitsType(settings.timeControl())) {
			return Optional.of("time per move, which it does not play");
		}
		long ms = AutoJoin.msPerSide(settings.timeControl());
		// the estimate in milliseconds against the bounds in seconds, so that a millisecond beyond a bound is beyond it
		if (criteria.minSecondsPerSide() != null && ms < criteria.minSecondsPerSide() * 1_000L) {
			return Optional.of("a shorter time control than it plays");
		}
		if (criteria.maxSecondsPerSide() != null && ms > criteria.maxSecondsPerSide() * 1_000L) {
			return Optional.of("a longer time control than it plays");
		}
		if (criteria.maxMultiPv() != null && settings.multiPv() > criteria.maxMultiPv()) {
			return Optional.of("more MultiPV lines than it searches");
		}
		if (!AutoJoin.Ponder.fits(criteria.ponder(), settings.ponder())) {
			return Optional.of(settings.ponder() ? "pondering, which it does not want" : "no pondering, which it wants");
		}
		if (criteria.formats() != null && !criteria.formats().contains(formatName(settings.format()))) {
			return Optional.of("not a format it plays");
		}
		if (criteria.maxGames() != null && gamesPerEntry(settings) > criteria.maxGames()) {
			return Optional.of("more games than it plays in one tournament");
		}
		if (criteria.owners() != null && !criteria.owners().isEmpty()
				&& (owner == null || !criteria.owners().contains(owner))) {
			return Optional.of("not a tournament of a user it joins");
		}
		return Optional.empty();
	}

	/** The format as the protocol and the API name it. */
	static String formatName(Format format) {
		return switch (format) {
			// settings turn a double round robin into a round robin with two games per encounter (F17)
			case ROUND_ROBIN, DOUBLE_ROUND_ROBIN -> "round-robin";
			case GAUNTLET -> "gauntlet";
			case SWISS -> "swiss";
		};
	}

	/**
	 * The games an engine that joins by itself plays when every slot is filled: in a round robin one encounter with
	 * each other slot, in a gauntlet's field one with each challenger slot; each encounter in every cycle (F17); in a
	 * Swiss one encounter per round (F36).
	 */
	static long gamesPerEntry(TournamentSettings settings) {
		if (settings.format() == Format.SWISS) {
			// one encounter per round (F36)
			return (long) settings.swiss().roundsFor(Math.max(2, settings.totalSlots())) * settings.encounterGames();
		}
		long opponents = settings.gauntlet() ? settings.slots().stream().filter(Slot::isChallenger).count()
				: Math.max(0, settings.totalSlots() - 1);
		return opponents * settings.encounterGames() * settings.cycleCount();
	}

	/** Who an engine's client counts as when open slots are shared by user: its user, in yolo mode the client itself. */
	static String userOf(String client) {
		String user = Account.userOf(client);
		return user == null || user.equals(Account.YOLO.username()) ? client : user;
	}

	/**
	 * Draws who fills the slots: each empty user slot, in order, with one of its user's candidates (F21); then the
	 * free open slots in turns, first among the users who offered fillers, each with their next filler that fits in the
	 * order they offered them, then among the users with candidates (F30). Each turn goes to the user with the fewest
	 * entries in the tournament who still has an engine that fits; among equal users the first in one random order of
	 * all users. Of a user's candidates, one client is drawn at random among those with a candidate that fits; of that
	 * client's, its pick decides (F22): the first that fits in its order; round robin, the engines skipped before
	 * because they did not fit, then the next after the one that joined last, the first that fits; or one that fits at
	 * random. An engine that does not fit is skipped; nobody waits for it. No engine is taken twice.
	 *
	 * @param fillers the offered engines that may still enter, in the order they were offered
	 * @param candidates the matching engines, sorted by user, client and the engines' order on their client
	 * @param emptyUserSlots the empty user slots in their order
	 * @param freeOpenSlots how many open slots are free
	 * @param entriesPerUser how many active entries each user has in the tournament
	 * @param fits whether a candidate may still join by itself next to those taken so far (the client's limits and
	 *        its auto-join share)
	 * @param fillerFits whether a filler may still enter next to those taken so far (the client's limits)
	 * @param pickOf the pick of a client
	 * @param orderOf the engines of a client in its order
	 * @param turns per client, where its round robin stands
	 * @param seed the seed of the draw, logged so that the draw can be repeated
	 * @return the engines taken in the order of the turns, each with the slot it fills: a user slot's id or
	 *         {@link Entry#OPEN}
	 */
	static List<Taken> draw(List<Candidate> fillers, List<Candidate> candidates, List<Slot> emptyUserSlots,
			int freeOpenSlots, Map<String, Integer> entriesPerUser, BiPredicate<Candidate, List<Taken>> fits,
			BiPredicate<Candidate, List<Taken>> fillerFits, Function<String, AutoJoinPick> pickOf,
			Function<String, List<String>> orderOf, Map<String, Turn> turns, long seed) {
		var random = new Random(seed);
		var picker = new Picker(fits, pickOf, orderOf, new HashMap<>(turns), random);
		Map<String, List<Candidate>> byUser = byUser(candidates);
		Map<String, List<Candidate>> fillersByUser = byUser(fillers);
		Map<String, Integer> entries = new HashMap<>(entriesPerUser);
		List<Taken> taken = new ArrayList<>();
		for (Slot slot : emptyUserSlots) {
			picker.pick(byUser.get(slot.user()), taken, slot.id()).ifPresent(each -> {
				taken.add(each);
				entries.merge(each.candidate().user(), 1, Integer::sum);
			});
		}
		Set<String> everyone = new TreeSet<>(fillersByUser.keySet());
		everyone.addAll(byUser.keySet());
		List<String> order = new ArrayList<>(everyone);
		Collections.shuffle(order, random);
		int free = inTurns(order.stream().filter(fillersByUser::containsKey).toList(), entries, freeOpenSlots, taken,
				user -> fillersByUser.get(user)
					.stream()
					.filter(filler -> notTaken(filler, taken) && fillerFits.test(filler, taken))
					.findFirst()
					.map(filler -> new Taken(filler, Entry.OPEN, null, false)));
		inTurns(order.stream().filter(byUser::containsKey).toList(), entries, free, taken,
				user -> picker.pick(byUser.get(user), taken, Entry.OPEN));
		return taken;
	}

	/**
	 * Gives the free open slots in turns, each to the first user in {@code order} with the fewest entries who still has
	 * an engine that fits; a user without one is left out from then on.
	 *
	 * @return the open slots still free
	 */
	private static int inTurns(List<String> order, Map<String, Integer> entries, int freeOpenSlots, List<Taken> taken,
			Function<String, Optional<Taken>> next) {
		int free = freeOpenSlots;
		Set<String> done = new HashSet<>();
		while (free > 0) {
			String user = null;
			for (String each : order) {
				if (!done.contains(each) && (user == null || entries.getOrDefault(each, 0) < entries.getOrDefault(user, 0))) {
					user = each;
				}
			}
			if (user == null) {
				break;
			}
			Optional<Taken> picked = next.apply(user);
			if (picked.isEmpty()) {
				done.add(user);
				continue;
			}
			taken.add(picked.get());
			entries.merge(user, 1, Integer::sum);
			free--;
		}
		return free;
	}

	private static Map<String, List<Candidate>> byUser(List<Candidate> candidates) {
		Map<String, List<Candidate>> byUser = new LinkedHashMap<>();
		candidates.forEach(candidate -> byUser.computeIfAbsent(candidate.user(), user -> new ArrayList<>()).add(candidate));
		return byUser;
	}

	/** Whether no engine of the same client and name was taken yet, as a filler or by itself. */
	private static boolean notTaken(Candidate candidate, List<Taken> taken) {
		return taken.stream().noneMatch(each -> each.candidate().entrant().equals(candidate.entrant()));
	}

	/** Picks one candidate of a user, keeping each client's round robin for the rest of the draw. */
	private record Picker(BiPredicate<Candidate, List<Taken>> fits, Function<String, AutoJoinPick> pickOf,
			Function<String, List<String>> orderOf, Map<String, Turn> turns, Random random) {

		Optional<Taken> pick(List<Candidate> own, List<Taken> taken, String slot) {
			if (own == null) {
				return Optional.empty();
			}
			Map<String, List<Candidate>> byClient = new LinkedHashMap<>();
			own.stream()
				.filter(candidate -> notTaken(candidate, taken))
				.forEach(candidate -> byClient.computeIfAbsent(candidate.client(), client -> new ArrayList<>()).add(candidate));
			List<String> clients = byClient.entrySet()
				.stream()
				.filter(each -> each.getValue().stream().anyMatch(candidate -> fits.test(candidate, taken)))
				.map(Map.Entry::getKey)
				.toList();
			if (clients.isEmpty()) {
				return Optional.empty();
			}
			String client = clients.size() == 1 ? clients.getFirst() : clients.get(random.nextInt(clients.size()));
			List<Candidate> ordered = byClient.get(client);
			List<Candidate> fitting = ordered.stream().filter(candidate -> fits.test(candidate, taken)).toList();
			return Optional.of(switch (pickOf.apply(client)) {
				case FIRST -> new Taken(fitting.getFirst(), slot, null, true);
				case RANDOM -> new Taken(fitting.get(random.nextInt(fitting.size())), slot, null, true);
				case ROUND_ROBIN -> roundRobin(client, ordered, taken, slot);
			});
		}

		/**
		 * Round robin: the engines owed a turn first, then those after the one that joined last; the first that fits
		 * joins. Those skipped before it are owed a turn; one that joins in its turn becomes the last.
		 */
		private Taken roundRobin(String client, List<Candidate> ordered, List<Taken> taken, String slot) {
			List<String> order = orderOf.apply(client);
			Turn turn = turns.getOrDefault(client, Turn.START);
			int lastAt = order.indexOf(turn.last());
			int size = Math.max(order.size(), 1);
			List<Candidate> line = ordered.stream()
				.sorted(Comparator.comparing((Candidate candidate) -> !turn.owed().contains(candidate.engine()))
					.thenComparingInt(candidate -> Math.floorMod(order.indexOf(candidate.engine()) - lastAt - 1, size)))
				.toList();
			List<String> owed = new ArrayList<>(turn.owed());
			for (Candidate candidate : line) {
				if (!fits.test(candidate, taken)) {
					if (!owed.contains(candidate.engine())) {
						owed.add(candidate.engine());
					}
					continue;
				}
				boolean wasOwed = owed.remove(candidate.engine());
				owed.retainAll(order);
				owed.sort(Comparator.comparingInt(order::indexOf));
				var after = new Turn(wasOwed ? turn.last() : candidate.engine(), List.copyOf(owed));
				turns.put(client, after);
				return new Taken(candidate, slot, after, true);
			}
			throw new IllegalStateException("no candidate fits, although the client was drawn for one");
		}
	}

	/**
	 * Where a client's round robin stands (F22).
	 *
	 * @param last the engine that last joined in its turn, or {@code null} to start from the top
	 * @param owed engines skipped because they did not fit, in the client's order: they come first next time
	 */
	record Turn(String last, List<String> owed) {

		/** Before any engine joined. */
		static final Turn START = new Turn(null, List.of());
	}

	/**
	 * A candidate taken by the draw.
	 *
	 * @param candidate the engine
	 * @param slot the slot it fills: a user slot's id or {@link Entry#OPEN}
	 * @param turn where its client's round robin stands after it, or {@code null} for the other picks and fillers
	 * @param auto whether it joins by itself; {@code false} for a filler its user offered (F30)
	 */
	record Taken(Candidate candidate, String slot, Turn turn, boolean auto) {
	}
}
