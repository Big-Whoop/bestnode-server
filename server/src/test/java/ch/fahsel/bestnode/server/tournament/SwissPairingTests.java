package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.tournament.SwissPairing.Board;
import ch.fahsel.bestnode.server.tournament.SwissPairing.Player;
import ch.fahsel.bestnode.server.tournament.SwissPairing.Round;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.IntStream;
import org.jgrapht.alg.matching.DenseEdmondsMaximumCardinalityMatching;
import org.jgrapht.graph.DefaultEdge;
import org.jgrapht.graph.SimpleGraph;
import org.junit.jupiter.api.Test;

/** The pairing of a Swiss round (F36, ADR 0054), on generated fields with random results. */
class SwissPairingTests {

	@Test
	void roundOnePairsTheTopHalfAgainstTheBottomHalfWithWhiteForTheHigherSeedOnOddBoards() {
		Round round = SwissPairing.pair(field(8), 1, false);

		assertThat(round.bye()).isNull();
		assertThat(round.boards()).containsExactly(new Board(1, "e1", "e5"), new Board(2, "e6", "e2"),
				new Board(3, "e3", "e7"), new Board(4, "e8", "e4"));
	}

	@Test
	void anOddFieldGivesTheByeToTheLowestSeedInRoundOne() {
		Round round = SwissPairing.pair(field(7), 1, false);

		assertThat(round.bye()).isEqualTo("e7");
		assertThat(round.boards()).extracting(Board::white).containsExactly("e1", "e5", "e3");
	}

	@Test
	void pairsEqualScoresAndTheByeGoesToTheLowestScoreWithoutOne() {
		List<Player> players = List.of(player("a", 1, 2, Set.of("e"), List.of(true), false),
				player("b", 2, 2, Set.of("d"), List.of(false), false), player("c", 3, 1, Set.of(), List.of(), true),
				player("d", 4, 0, Set.of("b"), List.of(true), false), player("e", 5, 0, Set.of("a"), List.of(false), false));

		Round round = SwissPairing.pair(players, 2, false);

		// d and e are lowest; e has the lower seed; c had its bye already
		assertThat(round.bye()).isEqualTo("e");
		assertThat(round.boards()).hasSize(2);
		assertThat(round.boards().getFirst()).satisfies(board -> assertThat(Set.of(board.white(), board.black()))
			.containsExactlyInAnyOrder("a", "b"));
		// a had White, b Black: a gets Black now
		assertThat(round.boards().getFirst().white()).isEqualTo("b");
	}

	@Test
	void generatedSwissesKeepEveryRuleWhileItCanBeKept() {
		var random = new SplittableRandom(36);
		for (int n = 3; n <= 64; n += n < 16 ? 1 : 7) {
			for (boolean twoGames : List.of(false, true)) {
				int rounds = n <= 12 ? n - 1 : Swiss.defaultRounds(n) + 1;
				play(n, rounds, twoGames, random.split());
			}
		}
	}

	@Test
	void theSameEntriesGiveTheSamePairing() {
		var random = new SplittableRandom(7);
		List<Player> players = new ArrayList<>();
		for (int i = 1; i <= 21; i++) {
			players.add(player("e" + i, i, random.nextInt(8), Set.of(), List.of(), false));
		}

		assertThat(SwissPairing.pair(players, 4, false)).isEqualTo(SwissPairing.pair(players.reversed(), 4, false));
	}

	@Test
	void pairsSixtyFourEntriesQuickly() {
		List<Player> players = field(64);
		SwissPairing.pair(players, 1, false);

		long start = System.nanoTime();
		for (int i = 0; i < 10; i++) {
			SwissPairing.pair(players, 1, false);
		}

		assertThat((System.nanoTime() - start) / 10 / 1_000_000).isLessThan(200);
	}

	/** Plays a Swiss of {@code n} entries with random results and checks every round's pairing. */
	private static void play(int n, int rounds, boolean twoGames, SplittableRandom random) {
		Map<String, Integer> points = new HashMap<>();
		Map<String, Set<String>> met = new HashMap<>();
		Map<String, List<Boolean>> colours = new HashMap<>();
		Set<String> byes = new HashSet<>();
		List<String> ids = IntStream.rangeClosed(1, n).mapToObj(i -> "e" + i).toList();
		ids.forEach(id -> {
			points.put(id, 0);
			met.put(id, new HashSet<>());
			colours.put(id, new ArrayList<>());
		});
		for (int r = 1; r <= rounds; r++) {
			List<Player> players = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				String id = ids.get(i);
				players.add(player(id, i + 1, points.get(id), met.get(id), colours.get(id), byes.contains(id)));
			}
			Round round = SwissPairing.pair(players, r, twoGames);
			String context = n + " entries, round " + r + (twoGames ? ", 2 games" : "");

			Set<String> seen = new HashSet<>();
			round.boards().forEach(board -> assertThat(seen.add(board.white()) && seen.add(board.black())).as(context).isTrue());
			if (round.bye() != null) {
				seen.add(round.bye());
				if (byes.contains(round.bye())) {
					assertThat(byes).as(context).containsAll(ids);
				}
			}
			assertThat(seen).as(context).hasSize(n);
			if (round.boards().stream().anyMatch(board -> met.get(board.white()).contains(board.black()))) {
				assertThat(pairableWithoutRepeat(ids, met, round.bye())).as(context + ": a repeat was avoidable").isFalse();
			}

			for (Board board : round.boards()) {
				met.get(board.white()).add(board.black());
				met.get(board.black()).add(board.white());
				colours.get(board.white()).add(true);
				colours.get(board.black()).add(false);
				int result = random.nextInt(3) * (twoGames ? 2 : 1);
				int total = twoGames ? 4 : 2;
				points.merge(board.white(), result, Integer::sum);
				points.merge(board.black(), total - result, Integer::sum);
			}
			if (round.bye() != null) {
				byes.add(round.bye());
				points.merge(round.bye(), twoGames ? 4 : 2, Integer::sum);
			}
			// late in a small field the no-repeat rule, which comes first, can leave only pairings that break a colour
			// rule; up to the default number of rounds and half the field the colour rules hold
			if (!twoGames && r <= Math.min(Swiss.defaultRounds(n), n / 2)) {
				for (String id : ids) {
					List<Boolean> history = colours.get(id);
					long whites = history.stream().filter(white -> white).count();
					assertThat(Math.abs(2 * whites - history.size())).as(context + ", colours of " + id).isLessThanOrEqualTo(2);
					int size = history.size();
					assertThat(size >= 3 && history.get(size - 1).equals(history.get(size - 2))
							&& history.get(size - 2).equals(history.get(size - 3))).as(context + ", three in a row for " + id).isFalse();
				}
			}
		}
	}

	/** Whether the entries other than the bye can be paired with nobody meeting a former opponent. */
	private static boolean pairableWithoutRepeat(List<String> ids, Map<String, Set<String>> met, String bye) {
		var graph = new SimpleGraph<String, DefaultEdge>(DefaultEdge.class);
		List<String> playing = ids.stream().filter(id -> !id.equals(bye)).toList();
		playing.forEach(graph::addVertex);
		for (int i = 0; i < playing.size(); i++) {
			for (int j = i + 1; j < playing.size(); j++) {
				if (!met.get(playing.get(i)).contains(playing.get(j))) {
					graph.addEdge(playing.get(i), playing.get(j));
				}
			}
		}
		return new DenseEdmondsMaximumCardinalityMatching<>(graph).getMatching().isPerfect();
	}

	private static List<Player> field(int n) {
		return IntStream.rangeClosed(1, n).mapToObj(i -> player("e" + i, i, 0, Set.of(), List.of(), false)).toList();
	}

	private static Player player(String id, int seed, int halfPoints, Set<String> opponents, List<Boolean> colours,
			boolean hadBye) {
		return new Player(id, seed, halfPoints, opponents, colours, hadBye);
	}
}
