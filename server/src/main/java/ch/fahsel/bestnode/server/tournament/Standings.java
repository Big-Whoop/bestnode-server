package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Standings and crosstable of a tournament. Points first; then Sonneborn-Berger; then the direct encounter
 * among the tied entries, if all of them met equally often; then games won on the board; otherwise the place
 * is shared. Forfeits count for points and Sonneborn-Berger, not as wins; byes count for nothing. Each entry also has
 * an Elo estimate with its 95 % interval and the likelihood of being stronger than the entry below (F18,
 * {@link Ratings}), from the counted games only. A gauntlet (F17) has two tables, the challengers first and then the
 * field, each ordered on its own, and its crosstable has the challengers as rows and the field as columns.
 *
 * @param standings the entries from first to last
 * @param crosstable per entry, in the order of the standings, its results against each other entry
 * @param summary the counted games by result
 */
public record Standings(List<Standing> standings, List<CrossRow> crosstable, Summary summary) {

	/** The group of a gauntlet's challengers (F17). */
	static final String CHALLENGER = "challenger";

	/** The group of a gauntlet's field (F17). */
	static final String FIELD = "field";

	public Standings {
		standings = List.copyOf(standings);
		crosstable = List.copyOf(crosstable);
	}

	/**
	 * The counted games of a tournament (F18): played to a result on the board, adjudicated ones included; forfeits,
	 * byes and aborted games not.
	 *
	 * @param games how many
	 * @param whiteWins won by white
	 * @param draws drawn
	 * @param blackWins won by black
	 */
	public record Summary(int games, int whiteWins, int draws, int blackWins) {
	}

	/**
	 * One entry's place.
	 *
	 * @param place from 1; shared places have the same number
	 * @param shared whether another entry has the same place
	 * @param entrant the entry ({@link Entry#id()})
	 * @param points its points
	 * @param sonnebornBerger its Sonneborn-Berger score
	 * @param directEncounter its points against the entries tied with it, if they all met equally often, else
	 *        {@code null}
	 * @param wins games won on the board
	 * @param played games played or forfeited
	 * @param withdrawn whether the entry was withdrawn
	 * @param elo its rating relative to the mean of the rated entries, in Elo; {@code null} without a counted game
	 * @param eloError half the width of its 95 % interval, in Elo; {@code null} without a counted game
	 * @param losNext the likelihood that it is stronger than the next entry in its table, 0 to 1; {@code null}
	 *        for the last place, when either has no rating, or when their difference has no spread
	 * @param percentage its points in per cent of the games played or forfeited, 0 before its first (F17)
	 * @param group {@code challenger} or {@code field} in a gauntlet, {@code null} in a round robin (F17)
	 */
	public record Standing(int place, boolean shared, String entrant, double points, double sonnebornBerger,
			Double directEncounter, int wins, int played, boolean withdrawn, Double elo, Double eloError,
			Double losNext, double percentage, String group) {
	}

	/**
	 * One row of the crosstable.
	 *
	 * @param entrant the entry ({@link Entry#id()})
	 * @param results per opponent its results in game order: {@code 1}, {@code ½}, {@code 0}, or {@code +} and
	 *        {@code −} for forfeits
	 */
	public record CrossRow(String entrant, Map<String, List<String>> results) {
	}

	static Standings of(Tournament tournament) {
		List<Scored> games = new ArrayList<>();
		for (Pairing pairing : tournament.pairings()) {
			if (!pairing.bye() && pairing.outcome() != null && (pairing.status() == Pairing.Status.PLAYED
					|| pairing.status() == Pairing.Status.FORFEIT)) {
				games.add(new Scored(pairing, pairing.status() == Pairing.Status.FORFEIT));
			}
		}
		Map<String, Integer> halves = new HashMap<>();
		Map<String, Integer> wins = new HashMap<>();
		Map<String, Integer> played = new HashMap<>();
		for (Entry entry : tournament.entries()) {
			halves.put(entry.id(), 0);
			wins.put(entry.id(), 0);
			played.put(entry.id(), 0);
		}
		for (Scored game : games) {
			for (String client : List.of(game.pairing().white(), game.pairing().black())) {
				halves.merge(client, game.halves(client), Integer::sum);
				played.merge(client, 1, Integer::sum);
				if (!game.forfeit() && game.halves(client) == 2) {
					wins.merge(client, 1, Integer::sum);
				}
			}
		}
		Map<String, Integer> sbQuarters = new HashMap<>();
		for (Entry entry : tournament.entries()) {
			int sum = 0;
			for (Scored game : games) {
				if (game.pairing().involves(entry.id())) {
					sum += halves.getOrDefault(game.opponent(entry.id()), 0) * game.halves(entry.id());
				}
			}
			sbQuarters.put(entry.id(), sum);
		}
		// a gauntlet's tables have no direct encounter: entries of one table never meet
		Map<String, Integer> direct = tournament.settings().gauntlet() ? Map.of()
				: directEncounter(tournament, games, halves, sbQuarters);
		Comparator<Entry> order = Comparator
			.comparing((Entry entry) -> halves.get(entry.id()), Comparator.reverseOrder())
			.thenComparing(entry -> sbQuarters.get(entry.id()), Comparator.reverseOrder())
			.thenComparing(entry -> direct.getOrDefault(entry.id(), 0), Comparator.reverseOrder())
			.thenComparing(entry -> wins.get(entry.id()), Comparator.reverseOrder());
		Ratings ratings = Ratings.of(Ratings.games(tournament.pairings()));
		Map<Set<String>, List<Scored>> byPair = games.stream()
			.collect(Collectors.groupingBy(game -> Set.of(game.pairing().white(), game.pairing().black())));
		List<Standing> standings = new ArrayList<>();
		if (!tournament.settings().gauntlet()) {
			List<Entry> sorted = tournament.entries().stream().sorted(order.thenComparingInt(Entry::number)).toList();
			standings.addAll(ranked(sorted, order, null, ratings, halves, sbQuarters, direct, wins, played));
			List<CrossRow> crosstable = sorted.stream().map(entry -> crossRow(entry.id(), sorted, byPair)).toList();
			return new Standings(standings, crosstable, summary(tournament.pairings()));
		}
		// a gauntlet (F17): entries of one table never meet, so the direct encounter never applies
		Set<String> challengers = tournament.challengers();
		List<Entry> first = tournament.entries()
			.stream()
			.filter(entry -> challengers.contains(entry.id()))
			.sorted(order.thenComparingInt(Entry::number))
			.toList();
		List<Entry> field = tournament.entries()
			.stream()
			.filter(entry -> !challengers.contains(entry.id()))
			.sorted(order.thenComparingInt(Entry::number))
			.toList();
		standings.addAll(ranked(first, order, CHALLENGER, ratings, halves, sbQuarters, direct, wins, played));
		standings.addAll(ranked(field, order, FIELD, ratings, halves, sbQuarters, direct, wins, played));
		List<CrossRow> crosstable = first.stream().map(entry -> crossRow(entry.id(), field, byPair)).toList();
		return new Standings(standings, crosstable, summary(tournament.pairings()));
	}

	/** The places of entries already in order, from 1, shared where the order sees no difference. */
	private static List<Standing> ranked(List<Entry> sorted, Comparator<Entry> order, String group, Ratings ratings,
			Map<String, Integer> halves, Map<String, Integer> sbQuarters, Map<String, Integer> direct,
			Map<String, Integer> wins, Map<String, Integer> played) {
		List<Standing> standings = new ArrayList<>();
		for (int i = 0; i < sorted.size(); i++) {
			Entry entry = sorted.get(i);
			int place = i + 1;
			while (place > 1 && order.compare(sorted.get(place - 2), entry) == 0) {
				place--;
			}
			boolean shared = (i > 0 && order.compare(sorted.get(i - 1), entry) == 0)
					|| (i + 1 < sorted.size() && order.compare(sorted.get(i + 1), entry) == 0);
			String client = entry.id();
			Integer de = direct.get(client);
			Double losNext = i + 1 < sorted.size() ? ratings.los(client, sorted.get(i + 1).id()) : null;
			int games = played.get(client);
			double percentage = games == 0 ? 0 : halves.get(client) * 50.0 / games;
			standings.add(new Standing(place, shared, client, halves.get(client) / 2.0, sbQuarters.get(client) / 4.0,
					de == null ? null : de / 2.0, wins.get(client), games, !entry.active(), ratings.elo(client),
					ratings.error(client), losNext, percentage, group));
		}
		return standings;
	}

	private static Summary summary(List<Pairing> pairings) {
		int games = 0;
		int whiteWins = 0;
		int draws = 0;
		int blackWins = 0;
		for (Pairing pairing : pairings) {
			if (!Ratings.counted(pairing)) {
				continue;
			}
			games++;
			switch (pairing.outcome()) {
				case WHITE_WINS -> whiteWins++;
				case BLACK_WINS -> blackWins++;
				default -> draws++;
			}
		}
		return new Summary(games, whiteWins, draws, blackWins);
	}

	/** Points in half points against the other entries tied on points and Sonneborn-Berger, where it applies. */
	private static Map<String, Integer> directEncounter(Tournament tournament, List<Scored> games,
			Map<String, Integer> halves, Map<String, Integer> sbQuarters) {
		Map<List<Integer>, Set<String>> groups = tournament.entries()
			.stream()
			.map(Entry::id)
			.collect(Collectors.groupingBy(client -> List.of(halves.get(client), sbQuarters.get(client)),
					Collectors.toSet()));
		Map<String, Integer> direct = new HashMap<>();
		for (Set<String> group : groups.values()) {
			if (group.size() < 2) {
				continue;
			}
			List<Scored> among = games.stream()
				.filter(game -> group.contains(game.pairing().white()) && group.contains(game.pairing().black()))
				.toList();
			Map<Set<String>, Long> meetings = among.stream()
				.collect(Collectors.groupingBy(game -> Set.of(game.pairing().white(), game.pairing().black()),
						Collectors.counting()));
			int pairs = group.size() * (group.size() - 1) / 2;
			boolean equally = meetings.size() == pairs && meetings.values().stream().distinct().count() == 1;
			if (!equally) {
				continue;
			}
			for (String client : group) {
				direct.put(client, among.stream()
					.filter(game -> game.pairing().involves(client))
					.mapToInt(game -> game.halves(client))
					.sum());
			}
		}
		return direct;
	}

	private static CrossRow crossRow(String entrant, List<Entry> order, Map<Set<String>, List<Scored>> byPair) {
		Map<String, List<String>> results = new LinkedHashMap<>();
		for (Entry opponent : order) {
			String other = opponent.id();
			if (other.equals(entrant)) {
				continue;
			}
			List<String> against = byPair.getOrDefault(Set.of(entrant, other), List.of())
				.stream()
				.map(game -> game.symbol(entrant))
				.toList();
			results.put(other, against);
		}
		return new CrossRow(entrant, results);
	}

	private record Scored(Pairing pairing, boolean forfeit) {

		int halves(String client) {
			return Objects.equals(client, pairing.white()) ? pairing.outcome().whiteHalves()
					: pairing.outcome().blackHalves();
		}

		String opponent(String client) {
			return Objects.equals(client, pairing.white()) ? pairing.black() : pairing.white();
		}

		String symbol(String client) {
			int score = halves(client);
			if (forfeit) {
				return score == 2 ? "+" : "−";
			}
			return switch (score) {
				case 2 -> "1";
				case 1 -> "½";
				default -> "0";
			};
		}
	}
}
