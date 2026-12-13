package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RatingsTests {

	@Test
	void matchesAnIndependentFitOfAFourEntryDoubleRoundRobin() {
		// Reference values from a separate implementation (Python with numpy: Hunter's MM algorithm for the fit, the
		// sandwich with numpy's inverse), over the same games: pairs (white halves of game 1, of game 2).
		List<Ratings.Game> games = new ArrayList<>();
		pair(games, "a", "b", 2, 1);
		pair(games, "a", "c", 2, 2);
		pair(games, "a", "d", 1, 2);
		pair(games, "b", "c", 1, 1);
		pair(games, "b", "d", 2, 0);
		pair(games, "c", "d", 1, 2);

		Ratings ratings = Ratings.of(games);

		assertThat(ratings.elo("a")).isCloseTo(0.0, within(0.1));
		assertThat(ratings.elo("b")).isCloseTo(38.9794, within(0.1));
		assertThat(ratings.elo("c")).isCloseTo(-38.9794, within(0.1));
		assertThat(ratings.elo("d")).isCloseTo(0.0, within(0.1));
		assertThat(ratings.error("a")).isCloseTo(121.6537, within(0.1));
		assertThat(ratings.error("b")).isCloseTo(170.0953, within(0.1));
		assertThat(ratings.error("c")).isCloseTo(71.2615, within(0.1));
		assertThat(ratings.error("d")).isCloseTo(166.397, within(0.1));
		assertThat(ratings.los("a", "b")).isCloseTo(0.3790, within(0.001));
		assertThat(ratings.los("b", "c")).isCloseTo(0.7868, within(0.001));
		double mean = (ratings.elo("a") + ratings.elo("b") + ratings.elo("c") + ratings.elo("d")) / 4;
		assertThat(mean).isCloseTo(0.0, within(0.001));
	}

	@Test
	void keepsPerfectScoresAndSeparatedGroupsFinite() {
		// a and b beat c and d every time; a-b and c-d are drawn; e beats everyone; f loses every game.
		List<Ratings.Game> games = new ArrayList<>();
		games.add(game("a", "c", 2));
		games.add(game("a", "d", 2));
		games.add(game("b", "c", 2));
		games.add(game("b", "d", 2));
		games.add(game("a", "b", 1));
		games.add(game("c", "d", 1));
		games.add(game("e", "a", 2));
		games.add(game("e", "c", 2));
		games.add(game("c", "f", 2));
		games.add(game("f", "d", 0));

		Ratings ratings = Ratings.of(games);

		for (String entrant : List.of("a", "b", "c", "d", "e", "f")) {
			assertThat(ratings.elo(entrant)).isFinite();
			assertThat(ratings.error(entrant)).isFinite();
		}
		assertThat(ratings.elo("e")).isGreaterThan(ratings.elo("a"));
		assertThat(ratings.elo("a")).isGreaterThan(ratings.elo("c"));
		assertThat(ratings.elo("b")).isGreaterThan(ratings.elo("d"));
		assertThat(ratings.elo("f")).isLessThan(ratings.elo("c")).isLessThan(ratings.elo("d"));
	}

	@Test
	void reducesToTheTrinomialHeadToHeadForTwoEntries() {
		List<Ratings.Game> games = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			games.add(game("a", "b", 2));
		}
		for (int i = 0; i < 50; i++) {
			games.add(game("a", "b", 1));
		}
		for (int i = 0; i < 20; i++) {
			games.add(game("a", "b", 0));
		}

		Ratings ratings = Ratings.of(games);

		// W 30, D 50, L 20: the head-to-head prints +34.9 ±48.5 (fastchess); the prior moves the fit by a little.
		assertThat(ratings.elo("a") - ratings.elo("b")).isCloseTo(34.9, within(1.0));
		assertThat(Ratings.Z95 * ratings.differenceDeviation("a", "b")).isCloseTo(48.5, within(1.0));
	}

	@Test
	void reducesToThePentanomialHeadToHeadForTwoEntriesWithPairs() {
		// Pairs [2, 10, 25, 9, 4] (LL, LD, DD or WL, WD, WW): the head-to-head prints +10.4 ±44.8.
		List<Ratings.Game> games = new ArrayList<>();
		int[][] splits = { { 0, 2 }, { 0, 1 }, { 1, 1 }, { 1, 0 }, { 2, 0 } };
		int[] counts = { 2, 10, 25, 9, 4 };
		for (int k = 0; k < counts.length; k++) {
			for (int i = 0; i < counts[k]; i++) {
				// a has white in game 1, b in game 2; white halves of each game.
				pair(games, "a", "b", splits[k][0], splits[k][1]);
			}
		}

		Ratings ratings = Ratings.of(games);

		assertThat(ratings.elo("a") - ratings.elo("b")).isCloseTo(10.4, within(1.0));
		assertThat(Ratings.Z95 * ratings.differenceDeviation("a", "b")).isCloseTo(44.8, within(1.0));
	}

	@Test
	void widensTheIntervalForPairsThatGoTheSameWayAndNarrowsItForPairsThatSplit() {
		// The same twenty games: ten wins and ten losses of a, once as pairs and once unpaired.
		List<Ratings.Game> together = new ArrayList<>();
		List<Ratings.Game> split = new ArrayList<>();
		List<Ratings.Game> unpaired = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			pair(together, "a", "b", 2, 0); // a wins both
			pair(together, "a", "b", 0, 2); // a loses both
			pair(split, "a", "b", 2, 2); // one win each
			pair(split, "a", "b", 2, 2);
		}
		for (Ratings.Game game : together) {
			unpaired.add(new Ratings.Game(game.white(), game.black(), game.whiteHalves(), new Object()));
		}

		double pairedTogether = Ratings.of(together).differenceDeviation("a", "b");
		double pairedSplit = Ratings.of(split).differenceDeviation("a", "b");
		double independent = Ratings.of(unpaired).differenceDeviation("a", "b");

		assertThat(pairedTogether).isGreaterThan(independent * 1.2);
		assertThat(pairedSplit).isLessThan(independent / 10);
	}

	@Test
	void losIsBelowAHalfWhenTheOtherIsRatedHigher() {
		List<Ratings.Game> games = List.of(game("a", "b", 2), game("b", "a", 1), game("a", "b", 0), game("b", "a", 2));

		Ratings ratings = Ratings.of(games);

		assertThat(ratings.elo("b")).isGreaterThan(ratings.elo("a"));
		assertThat(ratings.los("a", "b")).isLessThan(0.5);
		assertThat(ratings.los("b", "a")).isGreaterThan(0.5);
		assertThat(ratings.los("a", "nobody")).isNull();
		assertThat(ratings.elo("nobody")).isNull();
	}

	@Test
	void hasNoLosWhereTheDifferenceHasNoSpread() {
		Ratings ratings = Ratings.of(List.of(game("a", "b", 1), game("b", "a", 1)));

		assertThat(ratings.elo("a")).isCloseTo(0.0, within(0.001));
		assertThat(ratings.error("a")).isCloseTo(0.0, within(0.001));
		assertThat(ratings.los("a", "b")).isNull();
	}

	@Test
	void normalDistributionFunction() {
		assertThat(Ratings.phi(0)).isCloseTo(0.5, within(1e-7));
		assertThat(Ratings.phi(1.959963984540054)).isCloseTo(0.975, within(1e-6));
		assertThat(Ratings.phi(-1)).isCloseTo(0.158655, within(1e-6));
	}

	private static Ratings.Game game(String white, String black, int whiteHalves) {
		return new Ratings.Game(white, black, whiteHalves, new Object());
	}

	private static void pair(List<Ratings.Game> games, String first, String second, int firstWhite, int secondWhite) {
		Object unit = new Object();
		games.add(new Ratings.Game(first, second, firstWhite, unit));
		games.add(new Ratings.Game(second, first, secondWhite, unit));
	}
}
