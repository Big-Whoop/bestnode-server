package ch.fahsel.bestnode.server.tournament;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jgrapht.Graph;
import org.jgrapht.alg.matching.blossom.v5.KolmogorovWeightedPerfectMatching;
import org.jgrapht.alg.matching.blossom.v5.ObjectiveSense;
import org.jgrapht.graph.DefaultWeightedEdge;
import org.jgrapht.graph.SimpleWeightedGraph;

/**
 * The pairing of one Swiss round (F36, ADR 0054): one minimum-weight perfect matching of the active entries, each pair
 * weighted by criteria whose weights keep their order:
 * <ol>
 * <li>no repeat pairing;</li>
 * <li>no colour that would give an entry the same colour three times in a row or a colour difference beyond ±2 (with
 * one game per encounter);</li>
 * <li>equal scores: the squared score difference of the pair;</li>
 * <li>the colour each entry is due (one game per encounter);</li>
 * <li>within a score group the top half meets the bottom half.</li>
 * </ol>
 * With an odd number of entries the bye is given before the matching to the entry with the lowest score that has had
 * none, the lowest seed among equals. The same entries always give the same pairing.
 */
final class SwissPairing {

	private SwissPairing() {
	}

	/**
	 * An active entry as the round before left it.
	 *
	 * @param id the entrant
	 * @param seed its seed, 1 for the top
	 * @param halfPoints its score in half points, byes included
	 * @param opponents whom it has met
	 * @param colours the colours of its first games of each encounter so far, oldest first: {@code true} for White
	 * @param hadBye whether it has had a bye
	 */
	record Player(String id, int seed, int halfPoints, Set<String> opponents, List<Boolean> colours, boolean hadBye) {

		Player {
			opponents = Set.copyOf(opponents);
			colours = List.copyOf(colours);
		}

		/** Whites minus blacks. */
		int balance() {
			return (int) colours.stream().filter(white -> white).count()
					- (int) colours.stream().filter(white -> !white).count();
		}

		/** Whether the last two colours were the same: {@code true} White twice, {@code false} Black twice. */
		Optional<Boolean> twice() {
			int size = colours.size();
			return size >= 2 && colours.get(size - 1).equals(colours.get(size - 2)) ? Optional.of(colours.get(size - 1))
					: Optional.empty();
		}

		/** Whether White is out of the question: it would be a third White in a row or a balance of +3. */
		boolean mustNotWhite() {
			return balance() >= 2 || twice().orElse(false);
		}

		/** Whether Black is out of the question. */
		boolean mustNotBlack() {
			return balance() <= -2 || twice().map(white -> !white).orElse(false);
		}

		/** The colour it is due: +1 White, −1 Black, 0 none. */
		int due() {
			int balance = balance();
			if (balance != 0) {
				return balance < 0 ? 1 : -1;
			}
			return colours.isEmpty() ? 0 : colours.getLast() ? -1 : 1;
		}
	}

	/**
	 * One board of the round.
	 *
	 * @param board from 1
	 * @param white White in its first game
	 * @param black Black in its first game
	 */
	record Board(int board, String white, String black) {
	}

	/**
	 * The round's pairing.
	 *
	 * @param boards the boards, by the higher score of the pair, then the higher seed
	 * @param bye the entrant that sits out, or {@code null}
	 */
	record Round(List<Board> boards, String bye) {
	}

	/** Pairs round {@code round} (from 1); {@code twoGames} with 2 games per encounter, where colours fall away. */
	static Round pair(List<Player> active, int round, boolean twoGames) {
		List<Player> players = active.stream().sorted(Comparator.comparingInt(Player::seed)).toList();
		String bye = null;
		if (players.size() % 2 == 1) {
			Player sitting = byeOf(players);
			bye = sitting.id();
			players = players.stream().filter(player -> player != sitting).toList();
		}
		List<Player[]> pairs = match(players, twoGames);
		List<Player[]> ordered = pairs.stream()
			.sorted(Comparator.comparingInt((Player[] pair) -> -Math.max(pair[0].halfPoints(), pair[1].halfPoints()))
				.thenComparingInt(pair -> Math.min(pair[0].seed(), pair[1].seed())))
			.toList();
		List<Board> boards = new ArrayList<>();
		for (Player[] pair : ordered) {
			int board = boards.size() + 1;
			boolean firstWhite = firstHasWhite(pair[0], pair[1], round, board);
			boards.add(firstWhite ? new Board(board, pair[0].id(), pair[1].id())
					: new Board(board, pair[1].id(), pair[0].id()));
		}
		return new Round(List.copyOf(boards), bye);
	}

	/** Who sits out: the lowest score without a bye, the lowest seed among equals; everyone had one: the same of all. */
	private static Player byeOf(List<Player> players) {
		Comparator<Player> lowest = Comparator.comparingInt(Player::halfPoints).thenComparing(Player::seed,
				Comparator.reverseOrder());
		return players.stream()
			.filter(player -> !player.hadBye())
			.min(lowest)
			.orElseGet(() -> players.stream().min(lowest).orElseThrow());
	}

	/** The minimum-weight perfect matching of an even number of players, each pair lower seed first. */
	private static List<Player[]> match(List<Player> players, boolean twoGames) {
		int n = players.size();
		if (n == 0) {
			return List.of();
		}
		Weights weights = Weights.of(players, twoGames);
		Graph<Integer, DefaultWeightedEdge> graph = new SimpleWeightedGraph<>(DefaultWeightedEdge.class);
		for (int i = 0; i < n; i++) {
			graph.addVertex(i);
		}
		for (int i = 0; i < n; i++) {
			for (int j = i + 1; j < n; j++) {
				DefaultWeightedEdge edge = graph.addEdge(i, j);
				graph.setEdgeWeight(edge, weights.of(players.get(i), players.get(j)));
			}
		}
		var matching = new KolmogorovWeightedPerfectMatching<>(graph, ObjectiveSense.MINIMIZE).getMatching();
		List<Player[]> pairs = new ArrayList<>();
		for (DefaultWeightedEdge edge : matching.getEdges()) {
			int a = graph.getEdgeSource(edge);
			int b = graph.getEdgeTarget(edge);
			pairs.add(new Player[] { players.get(Math.min(a, b)), players.get(Math.max(a, b)) });
		}
		return pairs;
	}

	/**
	 * Whether the first of the pair (the higher seed) gets White in the first game: the colour a player must not get
	 * decides, then the colour each is due, the stronger claim first; with equal claims the higher seed gets the colour
	 * it did not have last, and in round 1, or without any history, White on odd boards.
	 */
	private static boolean firstHasWhite(Player first, Player second, int round, int board) {
		boolean whiteBad = first.mustNotWhite() || second.mustNotBlack();
		boolean blackBad = first.mustNotBlack() || second.mustNotWhite();
		if (whiteBad != blackBad) {
			return blackBad;
		}
		int firstClaim = Math.abs(first.balance()) * first.due();
		int secondClaim = Math.abs(second.balance()) * second.due();
		if (firstClaim != secondClaim) {
			return firstClaim > secondClaim;
		}
		if (first.due() != second.due()) {
			return first.due() > second.due();
		}
		if (round > 1 && !first.colours().isEmpty()) {
			return !first.colours().getLast();
		}
		return board % 2 == 1;
	}

	/** The weights of the criteria, each above the most all lower ones can add up to over a whole round. */
	private record Weights(double repeat, double absolute, double score, double colour, boolean twoGames,
			Map<String, int[]> groupPlaces) {

		static Weights of(List<Player> players, boolean twoGames) {
			long n = players.size();
			// per pair at most n for the seeds, 2 for the colours; summed over n / 2 pairs, then one step above
			double colour = n * n + 1;
			double score = colour * (2 * n + 1);
			int top = players.stream().mapToInt(Player::halfPoints).max().orElse(0);
			int bottom = players.stream().mapToInt(Player::halfPoints).min().orElse(0);
			long spread = (long) (top - bottom) * (top - bottom);
			double absolute = score * (spread * n + 1);
			double repeat = absolute * (n + 1);
			Map<Integer, List<Player>> groups = new HashMap<>();
			players.forEach(player -> groups.computeIfAbsent(player.halfPoints(), points -> new ArrayList<>()).add(player));
			Map<String, int[]> places = new HashMap<>();
			groups.values().forEach(group -> {
				List<Player> bySeed = group.stream().sorted(Comparator.comparingInt(Player::seed)).toList();
				for (int i = 0; i < bySeed.size(); i++) {
					places.put(bySeed.get(i).id(), new int[] { i, bySeed.size() });
				}
			});
			return new Weights(repeat, absolute, score, colour, twoGames, Map.copyOf(places));
		}

		double of(Player a, Player b) {
			double weight = 0;
			if (a.opponents().contains(b.id())) {
				weight += repeat;
			}
			if (!twoGames) {
				boolean whiteImpossible = a.mustNotWhite() && b.mustNotBlack();
				boolean blackImpossible = a.mustNotBlack() && b.mustNotWhite();
				if (whiteImpossible && blackImpossible
						|| a.mustNotWhite() && b.mustNotWhite() || a.mustNotBlack() && b.mustNotBlack()) {
					weight += absolute;
				}
				if (a.due() != 0 && a.due() == b.due()) {
					weight += colour;
				}
			}
			int difference = a.halfPoints() - b.halfPoints();
			weight += score * difference * difference;
			if (difference == 0) {
				int[] placeA = groupPlaces.get(a.id());
				int[] placeB = groupPlaces.get(b.id());
				int half = placeA[1] / 2;
				weight += Math.abs(Math.abs(placeA[0] - placeB[0]) - half);
			}
			return weight;
		}
	}
}
