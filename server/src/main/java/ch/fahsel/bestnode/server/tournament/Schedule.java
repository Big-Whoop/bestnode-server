package ch.fahsel.bestnode.server.tournament;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * A tournament's schedule (F17, ADR 0029): who meets whom in one cycle (the Berger table of a round robin, or the
 * challengers against the field of a gauntlet), played {@code cycles} times with rounds numbered across the cycles,
 * every even cycle with the colours of the one before swapped, each encounter as one game or two back to back with
 * colours swapped, from the start position of its position number.
 */
final class Schedule {

	private Schedule() {
	}

	/**
	 * The schedule for the entrants in entry order, of which {@code challengers} are the challengers of a gauntlet,
	 * with positions drawn by {@code random} where the tournament draws them (F14), and position number p starting
	 * from {@code book.get(p - 1)} when the tournament has an opening book (F19); a list too short is taken again from
	 * its start. In playing order; a bye's games have status {@code bye}.
	 */
	static List<Pairing> pairings(List<String> entrants, Set<String> challengers, TournamentSettings settings,
			RandomGenerator random, List<StartPosition> book) {
		List<Encounter> cycle = cycle(entrants, challengers, settings);
		int rounds = cycle.stream().mapToInt(Encounter::round).max().orElse(0);
		int perCycle = (int) cycle.stream().filter(encounter -> !encounter.bye()).count();
		int count = positionCount(entrants.size(), challengerCount(entrants, challengers, settings), settings);
		List<StartPosition> positions = book.isEmpty()
				? settings.positionFens(count, random).stream().map(fen -> new StartPosition(fen, null)).toList() : book;
		boolean perRound = settings.positions() == PositionsPer.ROUND;
		List<Pairing> pairings = new ArrayList<>();
		for (int c = 1; c <= settings.cycleCount(); c++) {
			int group = positionGroup(c, settings);
			boolean swapped = c % 2 == 0;
			int encounter = 0;
			for (Encounter each : cycle) {
				int p = perRound ? group * rounds + each.round() : each.bye() ? 0 : group * perCycle + ++encounter;
				// a bye plays no game: it gets the first position, which is never shown as its own
				StartPosition start = positions.get((Math.max(p, 1) - 1) % positions.size());
				String first = swapped ? each.black() : each.white();
				String second = swapped ? each.white() : each.black();
				int round = (c - 1) * rounds + each.round();
				for (int game = 1; game <= settings.encounterGames(); game++) {
					String w = game == 1 ? first : second;
					String b = game == 1 ? second : first;
					Pairing.Status status = each.bye() ? Pairing.Status.BYE : Pairing.Status.PENDING;
					pairings.add(new Pairing(round, each.board(), game, w, b, start.fen(), status, null, null, null,
							null, start.opening()));
				}
			}
		}
		pairings.sort(Tournament.PLAYING_ORDER);
		return pairings;
	}

	/** The schedule of a round robin, without challengers and without a book. */
	static List<Pairing> pairings(List<String> entrants, TournamentSettings settings) {
		return pairings(entrants, Set.of(), settings, new SecureRandom(), List.of());
	}

	/**
	 * Which group of cycles shares its start positions (F17): with two games per encounter every cycle has its own,
	 * with one game the cycles are taken in pairs, so that the second plays the first one's positions with the colours
	 * swapped.
	 */
	private static int positionGroup(int cycle, TournamentSettings settings) {
		return settings.encounterGames() == 2 ? cycle - 1 : (cycle - 1) / 2;
	}

	/**
	 * How many position numbers the schedule has (F19, F17): per group of cycles that shares its positions, its rounds
	 * or its encounters without byes.
	 */
	static int positionCount(int entrants, int challengers, TournamentSettings settings) {
		int groups = positionGroup(settings.cycleCount(), settings) + 1;
		int each = settings.positions() == PositionsPer.ROUND ? roundsPerCycle(entrants, challengers, settings)
				: encountersPerCycle(entrants, challengers, settings);
		return Math.max(1, groups * each);
	}

	/** The games of the whole schedule, byes not counted (F17). */
	static long games(int entrants, int challengers, TournamentSettings settings) {
		return (long) encountersPerCycle(entrants, challengers, settings) * settings.encounterGames()
				* settings.cycleCount();
	}

	/** The rounds of one cycle. */
	static int roundsPerCycle(int entrants, int challengers, TournamentSettings settings) {
		if (settings.swissFormat()) {
			return settings.swiss().roundsFor(entrants);
		}
		if (settings.gauntlet()) {
			return Math.max(challengers, entrants - challengers);
		}
		return entrants % 2 == 1 ? entrants : Math.max(0, entrants - 1);
	}

	private static int encountersPerCycle(int entrants, int challengers, TournamentSettings settings) {
		if (settings.swissFormat()) {
			// an upper bound: entries withdrawn later make fewer
			return settings.swiss().roundsFor(entrants) * (entrants / 2);
		}
		return settings.gauntlet() ? challengers * (entrants - challengers) : entrants * (entrants - 1) / 2;
	}

	private static int challengerCount(List<String> entrants, Set<String> challengers, TournamentSettings settings) {
		return settings.gauntlet() ? (int) entrants.stream().filter(challengers::contains).count() : 0;
	}

	/** The encounters of one cycle, in playing order. */
	private static List<Encounter> cycle(List<String> entrants, Set<String> challengers, TournamentSettings settings) {
		List<Encounter> cycle = settings.gauntlet()
				? gauntlet(entrants.stream().filter(challengers::contains).toList(),
						entrants.stream().filter(entrant -> !challengers.contains(entrant)).toList())
				: Berger.table(entrants);
		return cycle.stream()
			.sorted(Comparator.comparingInt(Encounter::round).thenComparingInt(Encounter::board))
			.toList();
	}

	/**
	 * One cycle of a gauntlet (F17): with R = max(k, m) rounds, challenger i meets field engine j in round r exactly
	 * when (j − i) mod R = r − 1, so every challenger meets every field engine once and nobody plays twice in a round.
	 * Boards are numbered in challenger order; the challenger has White in odd rounds. Whoever has no opponent in a
	 * round sits it out; there are no byes.
	 */
	static List<Encounter> gauntlet(List<String> challengers, List<String> field) {
		int k = challengers.size();
		int m = field.size();
		int rounds = Math.max(k, m);
		List<Encounter> encounters = new ArrayList<>();
		for (int r = 0; r < rounds; r++) {
			int board = 0;
			for (int i = 0; i < k; i++) {
				int j = (i + r) % rounds;
				if (j < m) {
					String challenger = challengers.get(i);
					String other = field.get(j);
					boolean white = r % 2 == 0;
					encounters.add(new Encounter(r + 1, ++board, white ? challenger : other, white ? other : challenger));
				}
			}
		}
		return encounters;
	}

	/**
	 * One meeting of two entrants, or of an entrant and the bye, in a round of one cycle.
	 *
	 * @param round the round in the cycle, from 1
	 * @param board the board, from 1
	 * @param white White in the first game of the first cycle, or {@code null} for the bye
	 * @param black Black in it, or {@code null} for the bye
	 */
	record Encounter(int round, int board, String white, String black) {

		boolean bye() {
			return white == null || black == null;
		}
	}

	/**
	 * The pairings of round {@code round} of a Swiss (F36, ADR 0054), from the results of the rounds before: its active
	 * entries paired by {@link SwissPairing}, each encounter as one game or two with colours swapped from the start
	 * position of its position number (per round, or per encounter numbered across rounds as if every round had all
	 * entries), the bye as one bye per game.
	 */
	static List<Pairing> swissRound(Tournament tournament, int round) {
		TournamentSettings settings = tournament.settings();
		Map<String, Integer> halves = new HashMap<>();
		Standings.of(tournament)
			.standings()
			.forEach(standing -> halves.put(standing.entrant(), (int) Math.round(standing.points() * 2)));
		List<SwissPairing.Player> players = new ArrayList<>();
		for (Entry entry : tournament.activeEntries()) {
			String id = entry.id();
			Set<String> opponents = new HashSet<>();
			List<Boolean> colours = new ArrayList<>();
			boolean hadBye = false;
			for (Pairing pairing : tournament.pairings()) {
				if (!pairing.involves(id)) {
					continue;
				}
				if (pairing.bye()) {
					hadBye = true;
				}
				else {
					opponents.add(id.equals(pairing.white()) ? pairing.black() : pairing.white());
					if (pairing.game() == 1) {
						colours.add(id.equals(pairing.white()));
					}
				}
			}
			int seed = entry.seed() == null ? entry.number() : entry.seed();
			players.add(new SwissPairing.Player(id, seed, halves.getOrDefault(id, 0), opponents, colours, hadBye));
		}
		SwissPairing.Round paired = SwissPairing.pair(players, round, settings.encounterGames() == 2);
		List<StartPosition> positions = tournament.positions().isEmpty()
				? List.of(new StartPosition(settings.positionFens(1, new SecureRandom()).getFirst(), null))
				: tournament.positions();
		int perRound = tournament.entries().size() / 2;
		boolean byRound = settings.positions() == PositionsPer.ROUND;
		List<Pairing> pairings = new ArrayList<>();
		for (SwissPairing.Board board : paired.boards()) {
			int p = byRound ? round : (round - 1) * perRound + board.board();
			StartPosition start = positions.get((p - 1) % positions.size());
			for (int game = 1; game <= settings.encounterGames(); game++) {
				String white = game == 1 ? board.white() : board.black();
				String black = game == 1 ? board.black() : board.white();
				pairings.add(new Pairing(round, board.board(), game, white, black, start.fen(), Pairing.Status.PENDING,
						null, null, null, null, start.opening()));
			}
		}
		if (paired.bye() != null) {
			StartPosition start = positions.getFirst();
			for (int game = 1; game <= settings.encounterGames(); game++) {
				pairings.add(new Pairing(round, paired.boards().size() + 1, game, paired.bye(), null, start.fen(),
						Pairing.Status.BYE, null, null, null, null, start.opening()));
			}
		}
		pairings.sort(Tournament.PLAYING_ORDER);
		return pairings;
	}
}
