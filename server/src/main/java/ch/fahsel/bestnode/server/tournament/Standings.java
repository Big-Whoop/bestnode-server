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
 * is shared. Forfeits count for points and Sonneborn-Berger, not as wins; byes count for nothing.
 *
 * @param standings the entries from first to last
 * @param crosstable per entry, in the order of the standings, its results against each other entry
 */
public record Standings(List<Standing> standings, List<CrossRow> crosstable) {

	public Standings {
		standings = List.copyOf(standings);
		crosstable = List.copyOf(crosstable);
	}

	/**
	 * One entry's place.
	 *
	 * @param place from 1; shared places have the same number
	 * @param shared whether another entry has the same place
	 * @param client the entry
	 * @param points its points
	 * @param sonnebornBerger its Sonneborn-Berger score
	 * @param directEncounter its points against the entries tied with it, if they all met equally often, else
	 *        {@code null}
	 * @param wins games won on the board
	 * @param played games played or forfeited
	 * @param withdrawn whether the entry was withdrawn
	 */
	public record Standing(int place, boolean shared, String client, double points, double sonnebornBerger,
			Double directEncounter, int wins, int played, boolean withdrawn) {
	}

	/**
	 * One row of the crosstable.
	 *
	 * @param client the entry
	 * @param results per opponent its results in game order: {@code 1}, {@code ½}, {@code 0}, or {@code +} and
	 *        {@code −} for forfeits
	 */
	public record CrossRow(String client, Map<String, List<String>> results) {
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
			halves.put(entry.client(), 0);
			wins.put(entry.client(), 0);
			played.put(entry.client(), 0);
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
				if (game.pairing().involves(entry.client())) {
					sum += halves.getOrDefault(game.opponent(entry.client()), 0) * game.halves(entry.client());
				}
			}
			sbQuarters.put(entry.client(), sum);
		}
		Map<String, Integer> direct = directEncounter(tournament, games, halves, sbQuarters);
		Comparator<Entry> order = Comparator
			.comparing((Entry entry) -> halves.get(entry.client()), Comparator.reverseOrder())
			.thenComparing(entry -> sbQuarters.get(entry.client()), Comparator.reverseOrder())
			.thenComparing(entry -> direct.getOrDefault(entry.client(), 0), Comparator.reverseOrder())
			.thenComparing(entry -> wins.get(entry.client()), Comparator.reverseOrder());
		List<Entry> sorted = tournament.entries().stream().sorted(order.thenComparingInt(Entry::number)).toList();
		List<Standing> standings = new ArrayList<>();
		for (int i = 0; i < sorted.size(); i++) {
			Entry entry = sorted.get(i);
			int place = i + 1;
			while (place > 1 && order.compare(sorted.get(place - 2), entry) == 0) {
				place--;
			}
			boolean shared = (i > 0 && order.compare(sorted.get(i - 1), entry) == 0)
					|| (i + 1 < sorted.size() && order.compare(sorted.get(i + 1), entry) == 0);
			String client = entry.client();
			Integer de = direct.get(client);
			standings.add(new Standing(place, shared, client, halves.get(client) / 2.0, sbQuarters.get(client) / 4.0,
					de == null ? null : de / 2.0, wins.get(client), played.get(client), !entry.active()));
		}
		List<CrossRow> crosstable = sorted.stream().map(entry -> crossRow(entry.client(), sorted, games)).toList();
		return new Standings(standings, crosstable);
	}

	/** Points in half points against the other entries tied on points and Sonneborn-Berger, where it applies. */
	private static Map<String, Integer> directEncounter(Tournament tournament, List<Scored> games,
			Map<String, Integer> halves, Map<String, Integer> sbQuarters) {
		Map<List<Integer>, Set<String>> groups = tournament.entries()
			.stream()
			.map(Entry::client)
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

	private static CrossRow crossRow(String client, List<Entry> order, List<Scored> games) {
		Map<String, List<String>> results = new LinkedHashMap<>();
		for (Entry opponent : order) {
			if (opponent.client().equals(client)) {
				continue;
			}
			List<String> against = games.stream()
				.filter(game -> game.pairing().involves(client) && game.pairing().involves(opponent.client()))
				.map(game -> game.symbol(client))
				.toList();
			results.put(opponent.client(), against);
		}
		return new CrossRow(client, results);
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
