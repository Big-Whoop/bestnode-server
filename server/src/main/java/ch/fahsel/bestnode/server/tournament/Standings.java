package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Standings and crosstable of a tournament. Points first; then Sonneborn-Berger; then the direct encounter
 * among the tied entries, if all of them met equally often; then games won on the board; otherwise the place
 * is shared. Forfeits count for points and Sonneborn-Berger, not as wins; byes count for nothing, except an entry's
 * first bye in a Swiss, which scores the points of a won encounter but is no game and no win (F36). Each entry also has
 * an Elo estimate with its 95 % interval and the likelihood of being stronger than the entry below (F18,
 * {@link Ratings}), from the counted games only. A gauntlet (F17) has two tables, the challengers first and then the
 * field, each ordered on its own, and its crosstable has the challengers as rows and the field as columns.
 *
 * @param standings the entries from first to last
 * @param crosstable per entry, in the order of the standings, its results against each other entry
 * @param summary the counted games by result
 */
public record Standings(List<Standing> standings, List<CrossRow> crosstable, Summary summary,
		List<Column> tiebreaks) {

	/** The group of a gauntlet's challengers (F17). */
	static final String CHALLENGER = "challenger";

	/** The group of a gauntlet's field (F17). */
	static final String FIELD = "field";

	public Standings {
		standings = List.copyOf(standings);
		crosstable = List.copyOf(crosstable);
		tiebreaks = tiebreaks == null ? List.of() : List.copyOf(tiebreaks);
	}

	/** Standings without tiebreak columns. */
	public Standings(List<Standing> standings, List<CrossRow> crosstable, Summary summary) {
		this(standings, crosstable, summary, List.of());
	}

	/**
	 * One tiebreak column of the standings (F38), in the tournament's order.
	 *
	 * @param key the tiebreak's key, as in the settings
	 * @param label its short label, the column header
	 * @param name its full name, the header's tooltip
	 */
	public record Column(String key, String label, String name) {

		static Column of(Tiebreak tiebreak) {
			return new Column(tiebreak.key(), tiebreak.label(), tiebreak.title());
		}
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
	 * @param tiebreaks its value of each of the tournament's tiebreaks, in their order (F38); {@code null} for a
	 *        direct encounter that does not apply
	 */
	public record Standing(int place, boolean shared, String entrant, double points, double sonnebornBerger,
			Double directEncounter, int wins, int played, boolean withdrawn, Double elo, Double eloError,
			Double losNext, double percentage, String group, List<Double> tiebreaks) {

		public Standing {
			tiebreaks = tiebreaks == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(tiebreaks));
		}

		/** A standing without tiebreak values. */
		public Standing(int place, boolean shared, String entrant, double points, double sonnebornBerger,
				Double directEncounter, int wins, int played, boolean withdrawn, Double elo, Double eloError,
				Double losNext, double percentage, String group) {
			this(place, shared, entrant, points, sonnebornBerger, directEncounter, wins, played, withdrawn, elo,
					eloError, losNext, percentage, group, List.of());
		}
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

	/**
	 * The byes of a Swiss that score (F36): each entry's first bye scores the points of a won encounter, as many games
	 * as an encounter has; a later bye scores nothing. By entrant, the games won.
	 */
	static Map<String, Integer> swissByes(Tournament tournament) {
		Map<String, Integer> firstRound = new HashMap<>();
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.status() == Pairing.Status.BYE) {
				String entrant = pairing.white() != null ? pairing.white() : pairing.black();
				if (entrant != null) {
					firstRound.merge(entrant, pairing.round(), Math::min);
				}
			}
		}
		Map<String, Integer> scored = new HashMap<>();
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.status() == Pairing.Status.BYE) {
				String entrant = pairing.white() != null ? pairing.white() : pairing.black();
				if (entrant != null && firstRound.get(entrant) == pairing.round()) {
					scored.merge(entrant, 1, Integer::sum);
				}
			}
		}
		return scored;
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
		if (tournament.settings().swissFormat()) {
			swissByes(tournament).forEach((entrant, won) -> halves.merge(entrant, 2 * won, Integer::sum));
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
		List<Tiebreak> chosen = tournament.settings().tiebreakOrder();
		Tiebreaks values = Tiebreaks.of(tournament, chosen, games.stream().map(Scored::view).toList(), halves, sbQuarters, wins, played);
		// a gauntlet's tables have no direct encounter: entries of one table never meet
		Map<String, Integer> direct = tournament.settings().gauntlet() ? Map.of()
				: directEncounter(tournament, games, halves, chosen, values);
		Comparator<Entry> order = Comparator.comparing((Entry entry) -> halves.get(entry.id()), Comparator.reverseOrder());
		for (Tiebreak tiebreak : chosen) {
			order = order.thenComparing(entry -> tiebreak == Tiebreak.DIRECT_ENCOUNTER
					? direct.getOrDefault(entry.id(), 0).doubleValue() : values.value(tiebreak, entry.id()),
					Comparator.reverseOrder());
		}
		Comparator<Entry> ordered = order;
		Function<String, List<Double>> row = client -> chosen.stream()
			.map(tiebreak -> tiebreak == Tiebreak.DIRECT_ENCOUNTER ? directValue(direct, client)
					: Double.valueOf(values.value(tiebreak, client)))
			.toList();
		List<Column> columns = chosen.stream().map(Column::of).toList();
		Ratings ratings = Ratings.of(Ratings.games(tournament.pairings()));
		Map<Set<String>, List<Scored>> byPair = games.stream()
			.collect(Collectors.groupingBy(game -> Set.of(game.pairing().white(), game.pairing().black())));
		List<Standing> standings = new ArrayList<>();
		if (!tournament.settings().gauntlet()) {
			List<Entry> sorted = tournament.entries().stream().sorted(ordered.thenComparingInt(Entry::number)).toList();
			standings.addAll(ranked(sorted, ordered, null, ratings, halves, sbQuarters, direct, wins, played, row));
			List<CrossRow> crosstable = sorted.stream().map(entry -> crossRow(entry.id(), sorted, byPair)).toList();
			return new Standings(standings, crosstable, summary(tournament.pairings()), columns);
		}
		// a gauntlet (F17): entries of one table never meet, so the direct encounter never applies
		Set<String> challengers = tournament.challengers();
		List<Entry> first = tournament.entries()
			.stream()
			.filter(entry -> challengers.contains(entry.id()))
			.sorted(ordered.thenComparingInt(Entry::number))
			.toList();
		List<Entry> field = tournament.entries()
			.stream()
			.filter(entry -> !challengers.contains(entry.id()))
			.sorted(ordered.thenComparingInt(Entry::number))
			.toList();
		standings.addAll(ranked(first, ordered, CHALLENGER, ratings, halves, sbQuarters, direct, wins, played, row));
		standings.addAll(ranked(field, ordered, FIELD, ratings, halves, sbQuarters, direct, wins, played, row));
		List<CrossRow> crosstable = first.stream().map(entry -> crossRow(entry.id(), field, byPair)).toList();
		return new Standings(standings, crosstable, summary(tournament.pairings()), columns);
	}

	/** The places of entries already in order, from 1, shared where the order sees no difference. */
	private static List<Standing> ranked(List<Entry> sorted, Comparator<Entry> order, String group, Ratings ratings,
			Map<String, Integer> halves, Map<String, Integer> sbQuarters, Map<String, Integer> direct,
			Map<String, Integer> wins, Map<String, Integer> played,
			Function<String, List<Double>> row) {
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
					ratings.error(client), losNext, percentage, group, row.apply(client)));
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

	/**
	 * Points in half points against the other entries tied on points and on every tiebreak chosen before the direct
	 * encounter, where all of them met equally often (F04, F38).
	 */
	private static Map<String, Integer> directEncounter(Tournament tournament, List<Scored> games,
			Map<String, Integer> halves, List<Tiebreak> chosen, Tiebreaks values) {
		int at = chosen.indexOf(Tiebreak.DIRECT_ENCOUNTER);
		if (at < 0) {
			return Map.of();
		}
		List<Tiebreak> before = chosen.subList(0, at);
		Map<List<Double>, Set<String>> groups = tournament.entries()
			.stream()
			.map(Entry::id)
			.collect(Collectors.groupingBy(client -> {
				List<Double> key = new ArrayList<>();
				key.add(halves.get(client).doubleValue());
				before.forEach(tiebreak -> key.add(values.value(tiebreak, client)));
				return key;
			}, Collectors.toSet()));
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

	/** The direct encounter in points, {@code null} where it does not apply. */
	private static Double directValue(Map<String, Integer> direct, String client) {
		Integer halves = direct.get(client);
		return halves == null ? null : halves / 2.0;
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

		Tiebreaks.Game view() {
			return new Tiebreaks.Game(pairing, forfeit);
		}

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
