package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RankingsTests {

	private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

	private static final UUID CUP = UUID.randomUUID();

	private static final UUID OTHER = UUID.randomUUID();

	private int round;

	@Test
	void ratesLikeTheFitOverTheSameGamesCentredOnTheListedSetups() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		// a and b play 30 games, c plays 4 against a: a and b are listed, c is provisional.
		for (int i = 0; i < 15; i++) {
			pair(games, CUP, "u1/pc/a", "u2/pc/b", 2, 1);
		}
		pair(games, CUP, "u1/pc/a", "u3/pc/c", 1, 1);
		pair(games, CUP, "u1/pc/a", "u3/pc/c", 2, 2);

		Rankings.Ranking ranking = Rankings.of(games, Map.of("u1/pc", "Ryzen 9"), T0, T0.plusSeconds(86_400));

		List<Ratings.Game> same = games.stream()
			.map(game -> new Ratings.Game(game.white(), game.black(), game.whiteHalves(),
					game.tournament() + "/" + game.round() + "/" + game.board()))
			.toList();
		Ratings fit = Ratings.of(same, setup -> !setup.equals("u3/pc/c"));
		Rankings.SetupRow a = row(ranking, "u1/pc/a");
		Rankings.SetupRow c = row(ranking, "u3/pc/c");
		assertThat(a.elo()).isCloseTo(fit.elo("u1/pc/a"), within(1e-9));
		assertThat(a.eloError()).isCloseTo(fit.error("u1/pc/a"), within(1e-9));
		assertThat(a.elo() + row(ranking, "u2/pc/b").elo()).as("the listed setups' mean is 0").isCloseTo(0, within(0.001));
		assertThat(a.provisional()).isFalse();
		assertThat(a.games()).isEqualTo(34);
		assertThat(a.machine()).isEqualTo("Ryzen 9");
		assertThat(a.user()).isEqualTo("u1");
		assertThat(a.client()).isEqualTo("u1/pc");
		assertThat(a.engine()).isEqualTo("a");
		assertThat(c.provisional()).isTrue();
		assertThat(ranking.setups()).extracting(Rankings.SetupRow::setup)
			.as("listed first, then provisional")
			.containsExactly("u1/pc/a", "u2/pc/b", "u3/pc/c");
		assertThat(ranking.setups()).extracting(Rankings.SetupRow::place).containsExactly(1, 2, 3);
	}

	@Test
	void aClosedUserIsNoLongerListedButTheirGamesStillCount() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		for (int i = 0; i < 15; i++) {
			pair(games, CUP, "u1/pc/a", "u2/pc/b", 2, 1);
			pair(games, CUP, "u1/pc/a", "u3/pc/c", 1, 1);
		}

		Rankings.Ranking all = Rankings.of(games, Map.of(), T0, T0);
		Rankings.Ranking closed = Rankings.of(games, Map.of(), Set.of("u2"), T0, T0);

		assertThat(closed.setups()).extracting(Rankings.SetupRow::setup).containsExactly("u1/pc/a", "u3/pc/c");
		assertThat(closed.users()).extracting(Rankings.UserRow::user).containsExactly("u1", "u3");
		assertThat(row(closed, "u1/pc/a").games()).as("the closed user's games still count").isEqualTo(60);
		assertThat(row(closed, "u1/pc/a").elo() - row(closed, "u3/pc/c").elo())
			.isCloseTo(row(all, "u1/pc/a").elo() - row(all, "u3/pc/c").elo(), within(1e-9));
		assertThat(closed.setups()).extracting(Rankings.SetupRow::place).containsExactly(1, 2);
	}

	@Test
	void listsASetupFromTwentyGames() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		for (int i = 0; i < 9; i++) {
			pair(games, CUP, "u1/pc/a", "u2/pc/b", 1, 1);
		}
		game(games, CUP, "u1/pc/a", "u2/pc/b", 2);

		Rankings.Ranking nineteen = Rankings.of(games, Map.of(), T0, T0);
		game(games, CUP, "u2/pc/b", "u1/pc/a", 1);
		Rankings.Ranking twenty = Rankings.of(games, Map.of(), T0, T0);

		assertThat(row(nineteen, "u1/pc/a").provisional()).isTrue();
		assertThat(row(twenty, "u1/pc/a").provisional()).isFalse();
	}

	@Test
	void ratesOnlyTheLargestConnectedGroupUntilAGameConnectsThem() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		pair(games, CUP, "u1/pc/a", "u2/pc/b", 2, 1);
		pair(games, CUP, "u2/pc/b", "u3/pc/c", 1, 0);
		pair(games, OTHER, "u4/pc/d", "u5/pc/e", 2, 2);

		Rankings.Ranking apart = Rankings.of(games, Map.of(), T0, T0);

		assertThat(row(apart, "u4/pc/d").connected()).isFalse();
		assertThat(row(apart, "u4/pc/d").elo()).isNull();
		assertThat(row(apart, "u4/pc/d").place()).isNull();
		assertThat(row(apart, "u1/pc/a").connected()).isTrue();
		assertThat(apart.setups().getLast().connected()).isFalse();
		assertThat(apart.users()).extracting(Rankings.UserRow::user).containsExactlyInAnyOrder("u1", "u2", "u3");

		game(games, OTHER, "u3/pc/c", "u4/pc/d", 1);
		Rankings.Ranking joined = Rankings.of(games, Map.of(), T0, T0);

		assertThat(joined.setups()).allSatisfy(row -> assertThat(row.connected()).isTrue());
		assertThat(row(joined, "u5/pc/e").elo()).isNotNull();
	}

	@Test
	void showsEachUserOnceWithTheirBestSetup() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			pair(games, CUP, "u1/fast/sf", "u2/pc/b", 2, 1);
			pair(games, CUP, "u1/slow/sf", "u2/pc/b", 1, 1);
		}

		Rankings.Ranking ranking = Rankings.of(games, Map.of(), T0, T0);

		assertThat(ranking.users()).extracting(Rankings.UserRow::user).containsExactly("u1", "u2");
		assertThat(ranking.users().getFirst().setup()).isEqualTo("u1/fast/sf");
		assertThat(ranking.users().getFirst().elo()).isEqualTo(row(ranking, "u1/fast/sf").elo());
		assertThat(ranking.users()).extracting(Rankings.UserRow::place).containsExactly(1, 2);
	}

	@Test
	void keepsASetupAcrossEngineVersionsAndNamesThemOnItsPage() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		games.add(new Rankings.RatedGame(CUP, "Cup", Visibility.PUBLIC, 1, 1, 1, "u1/pc/sf", "u2/pc/b", 2,
				T0.plusSeconds(10), "Stockfish 16", "B 1"));
		games.add(new Rankings.RatedGame(OTHER, "Secret", Visibility.PARTICIPANTS, 1, 1, 1, "u2/pc/b", "u1/pc/sf", 0,
				T0.plusSeconds(20), "B 1", "Stockfish 17"));
		games.add(new Rankings.RatedGame(OTHER, "Secret", Visibility.PARTICIPANTS, 2, 1, 1, "u1/pc/sf", "u2/pc/b", 1,
				T0.plusSeconds(30), "Stockfish 17", "B 1"));

		Rankings.Ranking ranking = Rankings.of(games, Map.of(), T0, T0);
		RankingController.SetupView page = RankingController.view("standard", row(ranking, "u1/pc/sf"), List.of(),
				ranking.games().stream().filter(game -> game.involves("u1/pc/sf")).toList(), "u1/pc/sf",
				Set.of(CUP));

		assertThat(ranking.setups()).filteredOn(row -> row.setup().startsWith("u1/")).hasSize(1);
		assertThat(row(ranking, "u1/pc/sf").lastIdName()).isEqualTo("Stockfish 17");
		assertThat(page.idNames()).extracting(RankingController.IdName::idName)
			.containsExactly("Stockfish 16", "Stockfish 17");
		assertThat(page.idNames().getLast().first()).isEqualTo(T0.plusSeconds(20));
		assertThat(page.idNames().getLast().last()).isEqualTo(T0.plusSeconds(30));
		assertThat(page.tournaments()).extracting(RankingController.TournamentPoints::name).containsExactly("Cup");
		assertThat(page.otherTournaments()).as("a tournament the viewer may not see is only counted").isEqualTo(1);
	}

	@Test
	void showsASetupByTheNameOfItsLastGameAndListsEveryNameItPlayedUnder() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		games.add(new Rankings.RatedGame(CUP, "Cup", Visibility.PUBLIC, 1, 1, 1, "u1/pc/k7m2q9xd", "u2/pc/b", 2,
				T0.plusSeconds(10), "Integral v8", "B 1", "Integral v8", "B 1"));
		games.add(new Rankings.RatedGame(CUP, "Cup", Visibility.PUBLIC, 2, 1, 1, "u2/pc/b", "u1/pc/k7m2q9xd", 0,
				T0.plusSeconds(20), "B 1", "Integral v8", "B 1", "Integral (MultiPV 2)"));

		Rankings.Ranking ranking = Rankings.of(games, Map.of(), T0, T0);
		RankingController.SetupView page = RankingController.view("standard", row(ranking, "u1/pc/k7m2q9xd"),
				List.of(), ranking.games(), "u1/pc/k7m2q9xd", Set.of(CUP));

		assertThat(row(ranking, "u1/pc/k7m2q9xd").displayName()).isEqualTo("Integral (MultiPV 2)");
		assertThat(ranking.users()).filteredOn(user -> user.user().equals("u1"))
			.extracting(Rankings.UserRow::displayName)
			.containsExactly("Integral (MultiPV 2)");
		assertThat(page.idNames()).extracting(RankingController.IdName::displayName, RankingController.IdName::idName)
			.containsExactly(tuple("Integral v8", "Integral v8"), tuple("Integral (MultiPV 2)", "Integral v8"));
	}

	@Test
	void splitsSetupNames() {
		assertThat(Rankings.Parts.of("peter/ryzen/sf")).isEqualTo(new Rankings.Parts("peter", "peter/ryzen", "sf"));
		assertThat(Rankings.Parts.of("ryzen/sf")).isEqualTo(new Rankings.Parts(null, "ryzen", "sf"));
	}

	private static Rankings.SetupRow row(Rankings.Ranking ranking, String setup) {
		return ranking.setups().stream().filter(row -> row.setup().equals(setup)).findFirst().orElseThrow();
	}

	/** One game in an encounter of its own. */
	private void game(List<Rankings.RatedGame> games, UUID tournament, String white, String black, int whiteHalves) {
		round++;
		games.add(new Rankings.RatedGame(tournament, "Cup", Visibility.PUBLIC, round, 1, 1, white, black, whiteHalves,
				T0.plusSeconds(round), null, null));
	}

	/** Two games of one encounter, colours swapped; white's halves in each. */
	private void pair(List<Rankings.RatedGame> games, UUID tournament, String first, String second, int firstWhite,
			int secondWhite) {
		round++;
		games.add(new Rankings.RatedGame(tournament, "Cup", Visibility.PUBLIC, round, 1, 1, first, second, firstWhite,
				T0.plusSeconds(round), "A", "B"));
		games.add(new Rankings.RatedGame(tournament, "Cup", Visibility.PUBLIC, round, 1, 2, second, first, secondWhite,
				T0.plusSeconds(round), "B", "A"));
	}
}
