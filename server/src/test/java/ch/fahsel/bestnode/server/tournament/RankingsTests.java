package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RankingsTests {

	private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

	private static final UUID CUP = UUID.randomUUID();

	private static final UUID OTHER = UUID.randomUUID();

	private int round;

	private final Map<Long, Rankings.Setup> setups = new HashMap<>();

	@Test
	void ratesLikeTheFitOverTheSameGamesCentredOnTheListedSetups() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		// a and b play 30 games, c plays 4 against a: a and b are listed, c is provisional.
		for (int i = 0; i < 15; i++) {
			pair(games, CUP, "u1/pc/a", "u2/pc/b", 2, 1);
		}
		pair(games, CUP, "u1/pc/a", "u3/pc/c", 1, 1);
		pair(games, CUP, "u1/pc/a", "u3/pc/c", 2, 2);

		Rankings.Ranking ranking = Rankings.of(games, setups, Map.of("u1/pc", "Ryzen 9"), T0.plusSeconds(86_400));

		List<Ratings.Game> same = games.stream()
			.map(game -> new Ratings.Game(game.white(), game.black(), game.whiteHalves(),
					game.tournament() + "/" + game.round() + "/" + game.board()))
			.toList();
		Ratings fit = Ratings.of(same, setup -> !setup.equals("u3/pc/c"));
		Rankings.SetupRow a = row(ranking, "u1/pc/a");
		Rankings.SetupRow c = row(ranking, "u3/pc/c");
		assertThat(a.id()).isNotEqualTo(row(ranking, "u2/pc/b").id());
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

		Rankings.Ranking all = Rankings.of(games, setups, Map.of(), T0);
		Rankings.Ranking closed = Rankings.of(games, setups, Map.of(), Set.of("u2"), T0);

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

		Rankings.Ranking nineteen = Rankings.of(games, setups, Map.of(), T0);
		game(games, CUP, "u2/pc/b", "u1/pc/a", 1);
		Rankings.Ranking twenty = Rankings.of(games, setups, Map.of(), T0);

		assertThat(row(nineteen, "u1/pc/a").provisional()).isTrue();
		assertThat(row(twenty, "u1/pc/a").provisional()).isFalse();
	}

	@Test
	void ratesOnlyTheLargestConnectedGroupUntilAGameConnectsThem() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		pair(games, CUP, "u1/pc/a", "u2/pc/b", 2, 1);
		pair(games, CUP, "u2/pc/b", "u3/pc/c", 1, 0);
		pair(games, OTHER, "u4/pc/d", "u5/pc/e", 2, 2);

		Rankings.Ranking apart = Rankings.of(games, setups, Map.of(), T0);

		assertThat(row(apart, "u4/pc/d").connected()).isFalse();
		assertThat(row(apart, "u4/pc/d").elo()).isNull();
		assertThat(row(apart, "u4/pc/d").place()).isNull();
		assertThat(row(apart, "u1/pc/a").connected()).isTrue();
		assertThat(apart.setups().getLast().connected()).isFalse();
		assertThat(apart.users()).extracting(Rankings.UserRow::user).containsExactlyInAnyOrder("u1", "u2", "u3");

		game(games, OTHER, "u3/pc/c", "u4/pc/d", 1);
		Rankings.Ranking joined = Rankings.of(games, setups, Map.of(), T0);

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

		Rankings.Ranking ranking = Rankings.of(games, setups, Map.of(), T0);

		assertThat(ranking.users()).extracting(Rankings.UserRow::user).containsExactly("u1", "u2");
		assertThat(ranking.users().getFirst().setup()).isEqualTo(row(ranking, "u1/fast/sf").id());
		assertThat(ranking.users().getFirst().elo()).isEqualTo(row(ranking, "u1/fast/sf").elo());
		assertThat(ranking.users()).extracting(Rankings.UserRow::place).containsExactly(1, 2);
	}

	@Test
	void ratesEachEngineVersionAsASetupOfItsOwnAndShowsItsPage() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		games.add(rated(CUP, "Cup", Visibility.PUBLIC, 1, "u1/pc/sf", "u2/pc/b", 2, T0.plusSeconds(10),
				"Stockfish 16", "B 1"));
		games.add(rated(OTHER, "Secret", Visibility.PARTICIPANTS, 1, "u2/pc/b", "u1/pc/sf", 0, T0.plusSeconds(20), "B 1",
				"Stockfish 17"));
		games.add(rated(OTHER, "Secret", Visibility.PARTICIPANTS, 2, "u1/pc/sf", "u2/pc/b", 1, T0.plusSeconds(30),
				"Stockfish 17", "B 1"));
		games.add(rated(CUP, "Cup", Visibility.PUBLIC, 2, "u1/pc/sf", "u2/pc/b", 1, T0.plusSeconds(40), "Stockfish 17",
				"B 1"));

		Rankings.Ranking ranking = Rankings.of(games, setups, Map.of(), T0);
		Rankings.SetupRow sf17 = ranking.setups()
			.stream()
			.filter(row -> "Stockfish 17".equals(row.version()))
			.findFirst()
			.orElseThrow();
		RankingController.SetupView page = RankingController.view("standard", sf17, List.of(),
				ranking.games().stream().filter(game -> game.involves(sf17.id())).toList(), sf17.id(), Set.of(CUP),
				List.of(), List.of(), List.of());

		assertThat(ranking.setups()).filteredOn(row -> row.setup().equals("u1/pc/sf"))
			.extracting(Rankings.SetupRow::version, Rankings.SetupRow::games)
			.containsExactlyInAnyOrder(tuple("Stockfish 16", 1), tuple("Stockfish 17", 3));
		assertThat(sf17.threads()).isEqualTo(8L);
		assertThat(sf17.hashMb()).isEqualTo(256L);
		assertThat(sf17.processor()).isEqualTo("Ryzen");
		assertThat(page.idNames()).extracting(RankingController.IdName::idName).containsExactly("Stockfish 17");
		assertThat(page.idNames().getLast().first()).isEqualTo(T0.plusSeconds(20));
		assertThat(page.idNames().getLast().last()).isEqualTo(T0.plusSeconds(40));
		assertThat(page.tournaments()).extracting(RankingController.TournamentPoints::name).containsExactly("Cup");
		assertThat(page.otherTournaments()).as("a tournament the viewer may not see is only counted").isEqualTo(1);
	}

	@Test
	void showsASetupByTheNameOfItsLastGameAndListsEveryNameItPlayedUnder() {
		List<Rankings.RatedGame> games = new ArrayList<>();
		games.add(rated(CUP, "Cup", Visibility.PUBLIC, 1, "u1/pc/k7m2q9xd", "u2/pc/b", 2, T0.plusSeconds(10),
				"Integral v8", "B 1", "Integral v8", "B 1"));
		games.add(rated(CUP, "Cup", Visibility.PUBLIC, 2, "u2/pc/b", "u1/pc/k7m2q9xd", 0, T0.plusSeconds(20), "B 1",
				"Integral v8", "B 1", "Integral (MultiPV 2)"));

		Rankings.Ranking ranking = Rankings.of(games, setups, Map.of(), T0);
		Rankings.SetupRow integral = row(ranking, "u1/pc/k7m2q9xd");
		RankingController.SetupView page = RankingController.view("standard", integral, List.of(), ranking.games(),
				integral.id(), Set.of(CUP), List.of(), List.of(), List.of());

		assertThat(integral.displayName()).isEqualTo("Integral (MultiPV 2)");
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
		games.add(rated(tournament, "Cup", Visibility.PUBLIC, round, white, black, whiteHalves, T0.plusSeconds(round),
				"E", "E"));
	}

	/** Two games of one encounter, colours swapped; white's halves in each. */
	private void pair(List<Rankings.RatedGame> games, UUID tournament, String first, String second, int firstWhite,
			int secondWhite) {
		round++;
		games.add(new Rankings.RatedGame(tournament, "Cup", Visibility.PUBLIC, round, 1, 1, first, second, firstWhite,
				T0.plusSeconds(round), "A", "B", "A", "B", setup(first, "E"), setup(second, "E")));
		games.add(new Rankings.RatedGame(tournament, "Cup", Visibility.PUBLIC, round, 1, 2, second, first, secondWhite,
				T0.plusSeconds(round), "B", "A", "B", "A", setup(second, "E"), setup(first, "E")));
	}

	private Rankings.RatedGame rated(UUID tournament, String name, Visibility visibility, int round, String white,
			String black, int whiteHalves, Instant endedAt, String whiteIdName, String blackIdName) {
		return rated(tournament, name, visibility, round, white, black, whiteHalves, endedAt, whiteIdName, blackIdName,
				whiteIdName, blackIdName);
	}

	private Rankings.RatedGame rated(UUID tournament, String name, Visibility visibility, int round, String white,
			String black, int whiteHalves, Instant endedAt, String whiteIdName, String blackIdName, String whiteName,
			String blackName) {
		return new Rankings.RatedGame(tournament, name, visibility, round, 1, 1, white, black, whiteHalves, endedAt,
				whiteIdName, blackIdName, whiteName, blackName, setup(white, whiteIdName), setup(black, blackIdName));
	}

	/** The setup of an entrant and {@code id name}: one per pair, on 8 threads with 256 MB hash on a Ryzen. */
	private long setup(String entrant, String version) {
		return setups.values()
			.stream()
			.filter(setup -> setup.entrant().equals(entrant) && Objects.equals(setup.version(), version))
			.findFirst()
			.orElseGet(() -> {
				var setup = new Rankings.Setup(setups.size() + 1, entrant, version, "Ryzen", 8L, 256L, true);
				setups.put(setup.id(), setup);
				return setup;
			})
			.id();
	}
}
