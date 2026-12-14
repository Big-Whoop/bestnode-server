package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Limits.AutoJoinPick;
import ch.fahsel.bestnode.server.account.Account;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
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
		long ms = AutoJoin.msPerSide(settings.initialMs(), settings.incrementMs());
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
		};
	}

	/**
	 * The games an engine that joins by itself plays when every slot is filled: in a round robin one encounter with
	 * each other slot, in a gauntlet's field one with each challenger slot; each encounter in every cycle (F17).
	 */
	static long gamesPerEntry(TournamentSettings settings) {
		long opponents = settings.gauntlet() ? settings.slots().stream().filter(Slot::isChallenger).count()
				: Math.max(0, settings.totalSlots() - 1);
		return opponents * settings.encounterGames() * settings.cycleCount();
	}

	/** Who an engine's client counts as for "one open slot per user": its user, in yolo mode the client itself. */
	static String userOf(String client) {
		String user = Account.userOf(client);
		return user == null || user.equals(Account.YOLO.username()) ? client : user;
	}

	/**
	 * Draws who fills the slots: each empty user slot, in order, with one of its user's candidates; then the free open
	 * slots with the remaining users who have no entry yet, in random order, each with one of their candidates. Of a
	 * user's candidates, one client is drawn at random among those with a candidate that fits; of that client's, its
	 * pick decides (F22): the first that fits in its order; round robin, the engines skipped before because they did
	 * not fit, then the next after the one that joined last, the first that fits; or one that fits at random. A
	 * candidate that does not fit is skipped; nobody waits for it.
	 *
	 * @param candidates the matching engines, sorted by user, client and the engines' order on their client
	 * @param emptyUserSlots the empty user slots in their order
	 * @param freeOpenSlots how many open slots are free
	 * @param usersWithEntry the users who already have an entry in the tournament
	 * @param fits whether a candidate may still join next to those taken so far (the client's limits)
	 * @param pickOf the pick of a client
	 * @param orderOf the engines of a client in its order
	 * @param turns per client, where its round robin stands
	 * @param seed the seed of the draw, logged so that the draw can be repeated
	 * @return the candidates taken, each with the slot it fills: a user slot's id or {@link Entry#OPEN}
	 */
	static List<Taken> draw(List<Candidate> candidates, List<Slot> emptyUserSlots, int freeOpenSlots,
			Set<String> usersWithEntry, BiPredicate<Candidate, List<Taken>> fits, Function<String, AutoJoinPick> pickOf,
			Function<String, List<String>> orderOf, Map<String, Turn> turns, long seed) {
		var random = new Random(seed);
		var picker = new Picker(fits, pickOf, orderOf, new HashMap<>(turns), random);
		Map<String, List<Candidate>> byUser = new LinkedHashMap<>();
		candidates.forEach(candidate -> byUser.computeIfAbsent(candidate.user(), user -> new ArrayList<>()).add(candidate));
		List<Taken> taken = new ArrayList<>();
		for (Slot slot : emptyUserSlots) {
			picker.pick(byUser.get(slot.user()), taken, slot.id()).ifPresent(taken::add);
		}
		List<String> users = new ArrayList<>(byUser.keySet());
		users.removeIf(user -> usersWithEntry.contains(user)
				|| taken.stream().anyMatch(each -> each.candidate().user().equals(user)));
		Collections.shuffle(users, random);
		int free = freeOpenSlots;
		for (String user : users) {
			if (free == 0) {
				break;
			}
			Optional<Taken> picked = picker.pick(byUser.get(user), taken, Entry.OPEN);
			if (picked.isPresent()) {
				taken.add(picked.get());
				free--;
			}
		}
		return taken;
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
				.filter(candidate -> taken.stream().noneMatch(each -> each.candidate().equals(candidate)))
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
				case FIRST -> new Taken(fitting.getFirst(), slot, null);
				case RANDOM -> new Taken(fitting.get(random.nextInt(fitting.size())), slot, null);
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
				return new Taken(candidate, slot, after);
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
	 * @param turn where its client's round robin stands after it, or {@code null} for the other picks
	 */
	record Taken(Candidate candidate, String slot, Turn turn) {
	}
}
