package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BergerTests {

	private static final String OTHER_FEN = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";

	@Test
	void followsTheFideTableForFourAndSix() {
		assertThat(labels(Berger.pairings(players(4), settings(Format.ROUND_ROBIN, List.of()))))
			.containsExactly("1:p1-p4", "1:p2-p3", "2:p4-p3", "2:p1-p2", "3:p2-p4", "3:p3-p1");
		assertThat(labels(Berger.pairings(players(6), settings(Format.ROUND_ROBIN, List.of()))).subList(0, 6))
			.containsExactly("1:p1-p6", "1:p2-p5", "1:p3-p4", "2:p6-p4", "2:p5-p3", "2:p1-p2");
	}

	@ParameterizedTest
	@ValueSource(ints = { 2, 3, 4, 5, 6, 7, 8, 9 })
	void everyPairMeetsOnceAndNobodyPlaysTwiceInARound(int count) {
		List<Pairing> pairings = Berger.pairings(players(count), settings(Format.ROUND_ROBIN, List.of()));
		int n = count % 2 == 0 ? count : count + 1;

		assertThat(pairings).hasSize(n / 2 * (n - 1));
		assertThat(pairings.stream().map(Pairing::round).distinct()).hasSize(n - 1);
		Set<Set<String>> pairs = new HashSet<>();
		for (Pairing pairing : pairings) {
			assertThat(pairs.add(new HashSet<>(java.util.Arrays.asList(pairing.white(), pairing.black())))).isTrue();
			assertThat(pairing.status()).isEqualTo(pairing.bye() ? Pairing.Status.BYE : Pairing.Status.PENDING);
		}
		for (int round = 1; round < n; round++) {
			int r = round;
			List<String> seated = pairings.stream()
				.filter(pairing -> pairing.round() == r)
				.flatMap(pairing -> java.util.stream.Stream.of(pairing.white(), pairing.black()))
				.toList();
			assertThat(new HashSet<>(seated)).hasSize(seated.size());
		}
		// Berger colours: nobody has more than one white more or less than black.
		Map<String, Integer> whites = new HashMap<>();
		pairings.stream().filter(pairing -> !pairing.bye()).forEach(pairing -> {
			whites.merge(pairing.white(), 1, Integer::sum);
			whites.merge(pairing.black(), -1, Integer::sum);
		});
		assertThat(whites.values()).allMatch(balance -> Math.abs(balance) <= 1);
	}

	@Test
	void playsBothColoursBackToBackInADoubleRoundRobin() {
		List<Pairing> pairings = Berger.pairings(players(3), settings(Format.DOUBLE_ROUND_ROBIN, List.of()));

		assertThat(pairings).hasSize(12);
		for (int i = 0; i < pairings.size(); i += 2) {
			Pairing first = pairings.get(i);
			Pairing second = pairings.get(i + 1);
			assertThat(first.game()).isEqualTo(1);
			assertThat(second.game()).isEqualTo(2);
			assertThat(second.white()).isEqualTo(first.black());
			assertThat(second.black()).isEqualTo(first.white());
			assertThat(second.startFen()).isEqualTo(first.startFen());
			assertThat(second.round()).isEqualTo(first.round());
		}
		long meetings = pairings.stream()
			.filter(pairing -> Objects.equals(pairing.white(), "p1") && Objects.equals(pairing.black(), "p2")
					|| Objects.equals(pairing.white(), "p2") && Objects.equals(pairing.black(), "p1"))
			.count();
		assertThat(meetings).isEqualTo(2);
	}

	@Test
	void takesTheStartPositionsRoundByRound() {
		List<Pairing> pairings = Berger.pairings(players(4),
				settings(Format.ROUND_ROBIN, List.of(Notation.START_FEN, OTHER_FEN)));

		assertThat(pairings).filteredOn(pairing -> pairing.round() == 1)
			.allMatch(pairing -> pairing.startFen().equals(Notation.START_FEN));
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 2)
			.allMatch(pairing -> pairing.startFen().equals(OTHER_FEN));
		assertThat(pairings).filteredOn(pairing -> pairing.round() == 3)
			.allMatch(pairing -> pairing.startFen().equals(Notation.START_FEN));
	}

	@Test
	void labelsGamesByRoundBoardAndGame() {
		Pairing pairing = Berger.pairings(players(4), settings(Format.DOUBLE_ROUND_ROBIN, List.of())).get(3);

		assertThat(pairing.label()).isEqualTo("1.2.2");
	}

	@Test
	void numbersTheByesBoardLastSoThatTheGamesStartAtBoardOne() {
		List<Pairing> pairings = Berger.pairings(players(7), settings(Format.DOUBLE_ROUND_ROBIN, List.of()));

		for (int round = 1; round <= 7; round++) {
			int r = round;
			List<Pairing> games = pairings.stream().filter(pairing -> pairing.round() == r).toList();
			assertThat(games).extracting(Pairing::label)
				.containsExactly(r + ".1.1", r + ".1.2", r + ".2.1", r + ".2.2", r + ".3.1", r + ".3.2", r + ".4.1", r + ".4.2");
			assertThat(games.subList(0, 6)).noneMatch(Pairing::bye);
			assertThat(games.subList(6, 8)).allMatch(Pairing::bye);
		}
		// the pairings are the table's: its first board in round 1 (p1 against the bye) is numbered last, so p2-p7 is 1.1
		assertThat(pairings.getFirst().white()).isEqualTo("p2");
		assertThat(pairings.getFirst().black()).isEqualTo("p7");
	}

	static TournamentSettings settings(Format format, List<String> startFens) {
		return new TournamentSettings("t", format, null, null, null, null, null, null, 64, startFens, RoundMode.AVAILABLE_OPPONENTS)
			.withDefaults(new TournamentProperties(64, 10_000));
	}

	private static List<String> players(int count) {
		return IntStream.rangeClosed(1, count).mapToObj(i -> "p" + i).toList();
	}

	private static List<String> labels(List<Pairing> pairings) {
		return pairings.stream().map(pairing -> pairing.round() + ":" + pairing.white() + "-" + pairing.black()).toList();
	}
}
