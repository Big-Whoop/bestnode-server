package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * The values of every tiebreak except the direct encounter, per entry (F38), from the counted games: played on the
 * board and forfeits. Points are in half points as in {@link Standings}; values come out as points.
 *
 * <p>
 * Buchholz has one term per encounter (a round and an opponent): the opponent's points. A bye, and an encounter
 * won by forfeit, give a term of the entry's own points instead, and these are the first ones a cut leaves out.
 */
final class Tiebreaks {

	/** A counted game, as {@link Standings} sees it. */
	record Game(Pairing pairing, boolean forfeit) {

		int halves(String client) {
			return Objects.equals(client, pairing.white()) ? pairing.outcome().whiteHalves()
					: pairing.outcome().blackHalves();
		}

		String opponent(String client) {
			return Objects.equals(client, pairing.white()) ? pairing.black() : pairing.white();
		}
	}

	private final Map<Tiebreak, Map<String, Double>> values;

	private Tiebreaks(Map<Tiebreak, Map<String, Double>> values) {
		this.values = values;
	}

	/** The value of {@code tiebreak} for the entry; 0 for the direct encounter, which {@link Standings} computes. */
	double value(Tiebreak tiebreak, String client) {
		return values.getOrDefault(tiebreak, Map.of()).getOrDefault(client, 0.0);
	}

	static Tiebreaks of(Tournament tournament, List<Game> games, Map<String, Integer> halves,
			Map<String, Integer> sbQuarters, Map<String, Integer> wins, Map<String, Integer> played) {
		Map<Tiebreak, Map<String, Double>> values = new HashMap<>();
		for (Tiebreak tiebreak : Tiebreak.values()) {
			values.put(tiebreak, new HashMap<>());
		}
		Map<String, Set<Integer>> byeRounds = new HashMap<>();
		for (Pairing pairing : tournament.pairings()) {
			if (pairing.bye() && pairing.status() == Pairing.Status.BYE) {
				String client = pairing.white() != null ? pairing.white() : pairing.black();
				if (client != null) {
					byeRounds.computeIfAbsent(client, any -> new TreeSet<>()).add(pairing.round());
				}
			}
		}
		Set<Integer> rounds = new TreeSet<>();
		games.forEach(game -> rounds.add(game.pairing().round()));
		byeRounds.values().forEach(rounds::addAll);
		Map<String, List<Game>> byEntry = new HashMap<>();
		for (Game game : games) {
			byEntry.computeIfAbsent(game.pairing().white(), any -> new ArrayList<>()).add(game);
			byEntry.computeIfAbsent(game.pairing().black(), any -> new ArrayList<>()).add(game);
		}
		for (Entry entry : tournament.entries()) {
			String client = entry.id();
			int own = halves.getOrDefault(client, 0);
			List<Game> mine = byEntry.getOrDefault(client, List.of());
			values.get(Tiebreak.SONNEBORN_BERGER).put(client, sbQuarters.getOrDefault(client, 0) / 4.0);
			values.get(Tiebreak.WINS).put(client, wins.getOrDefault(client, 0).doubleValue());
			values.get(Tiebreak.WINS_BLACK).put(client, (double) mine.stream()
				.filter(game -> !game.forfeit() && client.equals(game.pairing().black()) && game.halves(client) == 2)
				.count());
			values.get(Tiebreak.GAMES_BLACK).put(client,
					(double) mine.stream().filter(game -> !game.forfeit() && client.equals(game.pairing().black())).count());
			// Buchholz: one term per encounter, in half points
			Map<List<Object>, Term> encounters = new HashMap<>();
			for (Game game : mine) {
				String opponent = game.opponent(client);
				List<Object> key = List.of(game.pairing().round(), opponent);
				boolean wonByForfeit = game.forfeit() && game.halves(client) == 2;
				encounters.merge(key, new Term(wonByForfeit ? own : halves.getOrDefault(opponent, 0), wonByForfeit),
						(a, b) -> a.unplayed() ? a : b);
			}
			List<Term> terms = new ArrayList<>(encounters.values());
			byeRounds.getOrDefault(client, Set.of()).forEach(round -> terms.add(new Term(own, true)));
			values.get(Tiebreak.BUCHHOLZ).put(client, sum(terms) / 2.0);
			values.get(Tiebreak.BUCHHOLZ_CUT_1).put(client, sum(cut(terms, 1, 0)) / 2.0);
			values.get(Tiebreak.MEDIAN_BUCHHOLZ).put(client, sum(cut(terms, 1, 1)) / 2.0);
			// progressive: the running score after each round of the tournament so far
			Map<Integer, Integer> byRound = new HashMap<>();
			mine.forEach(game -> byRound.merge(game.pairing().round(), game.halves(client), Integer::sum));
			int running = 0;
			int progressive = 0;
			for (int round : rounds) {
				running += byRound.getOrDefault(round, 0);
				progressive += running;
			}
			values.get(Tiebreak.PROGRESSIVE).put(client, progressive / 2.0);
			// Koya: points against the entries that scored at least half of their possible points
			int koya = 0;
			for (Game game : mine) {
				String opponent = game.opponent(client);
				int possible = played.getOrDefault(opponent, 0);
				if (possible > 0 && halves.getOrDefault(opponent, 0) >= possible) {
					koya += game.halves(client);
				}
			}
			values.get(Tiebreak.KOYA).put(client, koya / 2.0);
		}
		return new Tiebreaks(values);
	}

	/**
	 * The terms without the {@code low} lowest and {@code high} highest; unplayed terms (byes, forfeit wins) are cut
	 * first among the lowest.
	 */
	private static List<Term> cut(List<Term> terms, int low, int high) {
		List<Term> sorted = new ArrayList<>(terms);
		sorted.sort(Comparator.comparing((Term term) -> !term.unplayed()).thenComparingInt(Term::halves));
		List<Term> rest = new ArrayList<>(sorted.subList(Math.min(low, sorted.size()), sorted.size()));
		rest.sort(Comparator.comparingInt(Term::halves));
		return rest.subList(0, Math.max(0, rest.size() - high));
	}

	private static int sum(List<Term> terms) {
		return terms.stream().mapToInt(Term::halves).sum();
	}

	/** One Buchholz term, in half points; unplayed for a bye or a forfeit win. */
	private record Term(int halves, boolean unplayed) {
	}
}
