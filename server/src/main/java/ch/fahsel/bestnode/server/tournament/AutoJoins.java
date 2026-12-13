package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.server.account.Account;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.BiPredicate;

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
	 * Draws who fills the slots: each empty user slot, in order, with one of its user's candidates at random; then the
	 * free open slots with the remaining users who have no entry yet, in random order, each with one of their
	 * candidates at random.
	 *
	 * @param candidates the matching engines, in any order
	 * @param emptyUserSlots the empty user slots in their order
	 * @param freeOpenSlots how many open slots are free
	 * @param usersWithEntry the users who already have an entry in the tournament
	 * @param fits whether a candidate may still join next to those taken so far (the client's limits)
	 * @param seed the seed of the draw, logged so that the draw can be repeated
	 * @return the candidates taken, each with the slot it fills: a user slot's id or {@link Entry#OPEN}
	 */
	static List<Taken> draw(List<Candidate> candidates, List<Slot> emptyUserSlots, int freeOpenSlots,
			Set<String> usersWithEntry, BiPredicate<Candidate, List<Taken>> fits, long seed) {
		var random = new Random(seed);
		Map<String, List<Candidate>> byUser = new LinkedHashMap<>();
		candidates.stream()
			.sorted(Comparator.comparing(Candidate::user).thenComparing(Candidate::client).thenComparing(Candidate::engine))
			.forEach(candidate -> byUser.computeIfAbsent(candidate.user(), user -> new ArrayList<>()).add(candidate));
		List<Taken> taken = new ArrayList<>();
		for (Slot slot : emptyUserSlots) {
			pick(byUser.get(slot.user()), taken, fits, random).ifPresent(candidate -> taken.add(new Taken(candidate, slot.id())));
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
			Optional<Candidate> picked = pick(byUser.get(user), taken, fits, random);
			if (picked.isPresent()) {
				taken.add(new Taken(picked.get(), Entry.OPEN));
				free--;
			}
		}
		return taken;
	}

	private static Optional<Candidate> pick(List<Candidate> own, List<Taken> taken,
			BiPredicate<Candidate, List<Taken>> fits, Random random) {
		if (own == null) {
			return Optional.empty();
		}
		List<Candidate> left = own.stream()
			.filter(candidate -> taken.stream().noneMatch(each -> each.candidate().equals(candidate)))
			.filter(candidate -> fits.test(candidate, taken))
			.toList();
		return left.isEmpty() ? Optional.empty() : Optional.of(left.get(random.nextInt(left.size())));
	}

	/**
	 * A candidate taken by the draw.
	 *
	 * @param candidate the engine
	 * @param slot the slot it fills: a user slot's id or {@link Entry#OPEN}
	 */
	record Taken(Candidate candidate, String slot) {
	}
}
