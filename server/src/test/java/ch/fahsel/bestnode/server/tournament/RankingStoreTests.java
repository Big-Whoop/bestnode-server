package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.game.GameRunner;
import ch.fahsel.bestnode.server.support.EmbeddedDatabase;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

/** What the rankings read from and write to PostgreSQL (F18 part 2, F46). */
@SpringBootTest
class RankingStoreTests {

	/** Long before any game the other tests play. */
	private static final Instant T0 = Instant.parse("2001-03-01T10:00:00Z");

	@Autowired
	RankingStore store;

	@Autowired
	TournamentRepository repository;

	@Autowired
	DatabaseClient database;

	@Autowired
	JsonMapper json;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		EmbeddedDatabase.register(registry);
	}

	@Test
	void readsAllCountedGamesOfRatedTournamentsOfTheVariantWithTheirSetups() {
		String before = store.fingerprint().block(Duration.ofSeconds(10));
		UUID rated = tournament("Rated", true, Variant.STANDARD);
		UUID unrated = tournament("Unrated", false, Variant.STANDARD);
		UUID chess960 = tournament("Rated 960", true, Variant.CHESS960);
		var pairings = new ArrayList<Pairing>();
		pairings.add(played(rated, 1, "u1/pc/a", "u2/pc/b", Outcome.WHITE_WINS, T0));
		pairings.add(played(rated, 2, "u2/pc/b", "u1/pc/a", Outcome.DRAW, T0.plusSeconds(60)));
		pairings.add(played(rated, 3, "u1/pc/a", "u2/pc/b", Outcome.BLACK_WINS, T0.plus(Duration.ofDays(200))));
		pairings.add(new Pairing(4, 1, 1, "u1/pc/a", "u2/pc/b", Notation.START_FEN, Pairing.Status.FORFEIT,
				Outcome.WHITE_WINS, null, null));
		repository.write(List.of(new Effects.SavePairings(rated, pairings))).block(Duration.ofSeconds(10));
		repository.write(List.of(new Effects.SavePairings(unrated,
				List.of(played(unrated, 1, "u1/pc/a", "u2/pc/b", Outcome.WHITE_WINS, T0)))))
			.block(Duration.ofSeconds(10));
		repository.write(List.of(new Effects.SavePairings(chess960,
				List.of(played(chess960, 1, "u1/pc/a", "u2/pc/b", Outcome.WHITE_WINS, T0)))))
			.block(Duration.ofSeconds(10));

		store.assignSetups().block(Duration.ofSeconds(10));
		List<Rankings.RatedGame> standard = store.games(Variant.STANDARD)
			.filter(game -> game.tournament().equals(rated) || game.tournament().equals(unrated))
			.collectList()
			.block(Duration.ofSeconds(10));
		List<Rankings.RatedGame> fischer = store.games(Variant.CHESS960)
			.filter(game -> game.tournament().equals(chess960))
			.collectList()
			.block(Duration.ofSeconds(10));

		assertThat(standard).as("not the unrated or the forfeit, but a game of any age")
			.extracting(Rankings.RatedGame::round, Rankings.RatedGame::whiteHalves)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(1, 2), org.assertj.core.groups.Tuple.tuple(2, 1),
					org.assertj.core.groups.Tuple.tuple(3, 0));
		assertThat(standard.get(0).whiteSetup()).as("one setup per entrant and id name")
			.isEqualTo(standard.get(1).blackSetup())
			.isEqualTo(standard.get(2).whiteSetup())
			.isNotEqualTo(standard.get(0).blackSetup());
		assertThat(standard.getFirst()).satisfies(game -> {
			assertThat(game.tournament()).isEqualTo(rated);
			assertThat(game.visibility()).isEqualTo(Visibility.PUBLIC);
			assertThat(game.whiteIdName()).isEqualTo("Engine u1/pc/a");
			assertThat(game.endedAt()).isEqualTo(T0);
		});
		assertThat(fischer).singleElement().satisfies(game -> assertThat(game.tournament()).isEqualTo(chess960));
		assertThat(store.fingerprint().block(Duration.ofSeconds(10))).isNotEqualTo(before);
	}

	/** F53: a game that could not go on after an update counts in its tournament, but in no ranking. */
	@Test
	void leavesOutADrawThatOnlyAnUpdateMade() {
		UUID rated = tournament("Rated update", true, Variant.STANDARD);
		Pairing drawn = played(rated, 1, "u1/pc/a", "u2/pc/b", Outcome.DRAW, T0);
		repository.write(List.of(new Effects.SavePairings(rated,
				List.of(drawn, played(rated, 2, "u2/pc/b", "u1/pc/a", Outcome.DRAW, T0))))).block(Duration.ofSeconds(10));
		database.sql("update game set reason = :reason where id = :id")
			.bind("reason", GameRunner.NOT_CONTINUED)
			.bind("id", drawn.gameId())
			.then()
			.block(Duration.ofSeconds(10));
		store.assignSetups().block(Duration.ofSeconds(10));

		assertThat(store.games(Variant.STANDARD).filter(game -> game.tournament().equals(rated)).collectList()
			.block(Duration.ofSeconds(10))).extracting(Rankings.RatedGame::round).containsExactly(2);
	}

	@Test
	void givesEachSetOfFeaturesItsOwnSetupAndCompletesSetupsWithUnknownValues() {
		String engine = "u7/pc/" + UUID.randomUUID();
		var legacy = new RankingStore.Side(engine, "SF 17", null);
		var eight = new RankingStore.Side(engine, "SF 17", new RankingStore.SideFeatures("Ryzen", 8L, 256L));
		var sixteen = new RankingStore.Side(engine, "SF 17", new RankingStore.SideFeatures("Ryzen", 16L, 256L));
		var newer = new RankingStore.Side(engine, "SF 18", new RankingStore.SideFeatures("Ryzen", 8L, 256L));
		var oldClient = new RankingStore.Side(engine, "SF 18", new RankingStore.SideFeatures(null, 4L, 64L));
		var oldClientUpdated = new RankingStore.Side(engine, "SF 18", new RankingStore.SideFeatures("Ryzen", 4L, 64L));

		long before = setupOf(legacy);
		long completed = setupOf(eight);
		long other = setupOf(sixteen);
		long back = setupOf(eight);
		long version = setupOf(newer);
		long unknownProcessor = setupOf(oldClient);
		long updated = setupOf(oldClientUpdated);

		assertThat(completed).as("the first game that knows the values completes the setup").isEqualTo(before);
		assertThat(other).as("other threads, another setup").isNotEqualTo(completed);
		assertThat(back).as("switching back continues the old one").isEqualTo(completed);
		assertThat(version).as("another version, another setup").isNotIn(completed, other);
		assertThat(unknownProcessor).isNotIn(completed, other, version);
		assertThat(updated).as("an updated client completes its setup's processor").isEqualTo(unknownProcessor);
		assertThat(store.setups().filter(setup -> setup.entrant().equals(engine)).collectList()
			.block(Duration.ofSeconds(10)))
			.extracting(Rankings.Setup::version, Rankings.Setup::processor, Rankings.Setup::threads,
					Rankings.Setup::optionsKnown)
			.containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("SF 17", "Ryzen", 8L, true),
					org.assertj.core.groups.Tuple.tuple("SF 17", "Ryzen", 16L, true),
					org.assertj.core.groups.Tuple.tuple("SF 18", "Ryzen", 8L, true),
					org.assertj.core.groups.Tuple.tuple("SF 18", "Ryzen", 4L, true));
		assertThat(setupOf(new RankingStore.Side(engine, "SF 17", null)))
			.as("an engine that was away plays as its setup that played last; none played yet, so the latest")
			.isIn(completed, other);
	}

	@Test
	void assignsTheSetupsOfNewGamesFromWhatTheirSidesRanWith() {
		UUID rated = tournament("Rated features", true, Variant.STANDARD);
		String white = "u6/pc/" + UUID.randomUUID();
		String black = "u6/pc/" + UUID.randomUUID();
		var pairings = new ArrayList<Pairing>();
		pairings.add(played(rated, 1, white, black, Outcome.WHITE_WINS, T0, "Ryzen", 8L));
		pairings.add(played(rated, 2, black, white, Outcome.DRAW, T0.plusSeconds(60), "Ryzen", 16L));
		pairings.add(played(rated, 3, white, black, Outcome.DRAW, T0.plusSeconds(120), "Ryzen", 8L));
		repository.write(List.of(new Effects.SavePairings(rated, pairings))).block(Duration.ofSeconds(10));

		store.assignSetups().block(Duration.ofSeconds(10));
		List<Rankings.RatedGame> games = store.games(Variant.STANDARD)
			.filter(game -> game.tournament().equals(rated))
			.collectList()
			.block(Duration.ofSeconds(10));

		assertThat(games).hasSize(3);
		assertThat(games.get(0).whiteSetup()).isEqualTo(games.get(2).whiteSetup())
			.isNotEqualTo(games.get(1).blackSetup());
	}

	@Test
	void keepsOneSnapshotPerSetupAndDay() {
		LocalDate day = LocalDate.parse("2001-03-02");
		long setup = setupOf(new RankingStore.Side("u9/pc/" + UUID.randomUUID(), "SF", null));

		Flux.concat(store.snapshot(day, Variant.STANDARD, row(setup, 10.0, 80.0, 20)),
				store.snapshot(day, Variant.STANDARD, row(setup, 12.5, 70.0, 22)),
				store.snapshot(day.plusDays(1), Variant.STANDARD, row(setup, 15.0, 60.0, 24)),
				store.snapshot(day, Variant.CHESS960, row(setup, -5.0, 90.0, 20)))
			.then()
			.block(Duration.ofSeconds(10));

		assertThat(store.history(Variant.STANDARD, setup).collectList().block(Duration.ofSeconds(10)))
			.containsExactly(new RankingStore.HistoryPoint(day, 12.5, 70.0, 22),
					new RankingStore.HistoryPoint(day.plusDays(1), 15.0, 60.0, 24));
		assertThat(store.history(Variant.CHESS960, setup).collectList().block(Duration.ofSeconds(10)))
			.containsExactly(new RankingStore.HistoryPoint(day, -5.0, 90.0, 20));
	}

	@Test
	void readsTheListedSetupsOfTheLastSnapshotDayOnOrBeforeADay() {
		// a variant of its own would need one; the days are far from the other tests' so that only these count
		LocalDate day = LocalDate.parse("1990-06-10");
		long best = setupOf(new RankingStore.Side("u8/pc/" + UUID.randomUUID(), "SF", null));
		long other = setupOf(new RankingStore.Side("u8/pc/" + UUID.randomUUID(), "SF", null));
		Flux.concat(store.snapshot(day.minusDays(3), Variant.CHESS960, row(best, 30.0, 50.0, 30)),
				store.snapshot(day.minusDays(3), Variant.CHESS960, row(other, 40.0, 50.0, 30)),
				store.snapshot(day.minusDays(1), Variant.CHESS960, row(best, 50.0, 50.0, 31)),
				store.snapshot(day.minusDays(1), Variant.CHESS960, row(other, 20.0, 50.0, 31)),
				store.snapshot(day.plusDays(1), Variant.CHESS960, row(other, 99.0, 50.0, 32)))
			.then()
			.block(Duration.ofSeconds(10));

		assertThat(store.ratingsOn(Variant.CHESS960, day).collectList().block(Duration.ofSeconds(10)))
			.containsExactly(new RankingStore.PastRating(day.minusDays(1), best, 50.0),
					new RankingStore.PastRating(day.minusDays(1), other, 20.0));
		assertThat(store.ratingsOn(Variant.CHESS960, day.minusDays(10)).collectList().block(Duration.ofSeconds(10)))
			.isEmpty();
	}

	@Test
	void readsTheMachinesClientsDescribe() {
		UUID user = UUID.randomUUID();
		String name = "m" + user.toString().substring(0, 8);
		database.sql("insert into app_user (id, username, created_at) values (:id, :name, now())")
			.bind("id", user)
			.bind("name", name)
			.then()
			.then(database.sql("""
					insert into client (id, user_id, name, token_hash, token_hint, created_at, machine)
					values (gen_random_uuid(), :user, 'ryzen', :hash, 'x', now(), 'Ryzen 9 9950X, 64 GB'),
					       (gen_random_uuid(), :user, 'laptop', :hash2, 'x', now(), null)
					""")
				.bind("user", user)
				.bind("hash", "h1" + user)
				.bind("hash2", "h2" + user)
				.then())
			.block(Duration.ofSeconds(10));

		assertThat(store.machines().collectList().block(Duration.ofSeconds(10)))
			.filteredOn(machine -> machine.client().startsWith(name + "/"))
			.containsExactly(new RankingStore.Machine(name + "/ryzen", "Ryzen 9 9950X, 64 GB"));
	}

	@Test
	void writesRankingsAndSetupPagesAsTheWebUiReadsThem() {
		Rankings.SetupRow row = row(42, 12.5, 70.0, 22);
		var ranking = new RankingController.RankingView("standard", T0, List.of(row),
				List.of(new Rankings.UserRow(1, "u9", 42, 12.5, 70.0, false, "SF 18")),
				List.of(new RankingStore.PastRating(LocalDate.parse("2001-02-23"), 42, 4.0)), null,
				List.of(new RankingController.WinView(42, "month", "2001-02", "February 2001")));
		var month = new RankingController.RankingView("standard", T0, List.of(row), List.of(), List.of(),
				RankingController.PeriodView.of(Period.of(Period.Kind.MONTH, "2001-02"), true, false, T0), List.of());
		var place = new RankingController.PeriodPlace("month", "2001-02", "February 2001", 1, 12.5, 70.0, 22, false);
		var page = new RankingController.SetupView("standard", row,
				List.of(new RankingStore.HistoryPoint(LocalDate.parse("2001-03-02"), 12.5, 70.0, 22)),
				List.of(new RankingController.IdName("SF 18", "SF 18", T0, T0, 22)), List.of(), 1, List.of(row),
				List.of(), List.of(place));

		assertThat(json.writeValueAsString(ranking)).contains("\"id\":42", "\"setup\":\"u9/pc/sf\"",
				"\"version\":\"SF 18\"", "\"processor\":\"AMD Ryzen 9 7950X 16-Core Processor\"", "\"threads\":16",
				"\"hashMb\":1024", "\"eloError\":70.0", "\"provisional\":false",
				"\"users\":[{\"place\":1,\"user\":\"u9\",\"setup\":42",
				"\"weekAgo\":[{\"day\":\"2001-02-23\",\"setup\":42,\"elo\":4.0}]", "\"period\":null",
				"\"wins\":[{\"setup\":42,\"kind\":\"month\",\"key\":\"2001-02\",\"label\":\"February 2001\"}]");
		assertThat(json.writeValueAsString(month)).contains("\"period\":{\"kind\":\"month\",\"key\":\"2001-02\"",
				"\"label\":\"February 2001\"", "\"from\":\"2001-02-01T00:00:00Z\"", "\"to\":\"2001-03-01T00:00:00Z\"",
				"\"final\":true", "\"previous\":null", "\"next\":\"2001-03\"")
			.doesNotContain("isFinal");
		assertThat(json.writeValueAsString(page)).contains("\"history\":[{\"day\":\"2001-03-02\",\"elo\":12.5",
				"\"idNames\":[{\"displayName\":\"SF 18\",\"idName\":\"SF 18\"", "\"otherTournaments\":1",
				"\"otherSetups\":[{", "\"current\":[]",
				"\"podiums\":[{\"kind\":\"month\",\"key\":\"2001-02\",\"label\":\"February 2001\",\"place\":1");
	}

	private UUID tournament(String name, boolean rated, Variant variant) {
		UUID id = UUID.randomUUID();
		TournamentSettings settings = new TournamentSettings(name + " " + id, Format.DOUBLE_ROUND_ROBIN, 30_000L, 0L, 1,
				false, Visibility.PUBLIC, List.of(), 0, List.of(), RoundMode.ROUND_BY_ROUND, variant, List.of(), null, null,
				null, null, null, null, null, rated);
		var tournament = new Tournament(id, settings, TournamentStatus.FINISHED, T0, T0, T0, List.of(), List.of());
		repository.write(List.of(new Effects.SaveTournament(tournament))).block(Duration.ofSeconds(10));
		return id;
	}

	private long setupOf(RankingStore.Side side) {
		return store.setupOf(side).block(Duration.ofSeconds(10));
	}

	private Pairing played(UUID tournament, int round, String white, String black, Outcome outcome, Instant endedAt) {
		return played(tournament, round, white, black, outcome, endedAt, null, null);
	}

	/** A game whose white ran with {@code threads} on {@code processor}; black likewise with 1 thread. */
	private Pairing played(UUID tournament, int round, String white, String black, Outcome outcome, Instant endedAt,
			String processor, Long threads) {
		UUID game = UUID.randomUUID();
		var insert = database.sql("""
				insert into game (id, tournament_id, round, white_client, white_engine, white_engine_id_name, black_client,
				                  black_engine, black_engine_id_name, start_fen, initial_ms, increment_ms, started_at,
				                  ended_at, result, termination, pgn, white_features_known, white_processor,
				                  white_threads, black_features_known, black_processor, black_threads)
				values (:id, :tournament, :round, 'pc', 'e', :whiteName, 'pc', 'e', :blackName, :fen, 30000, 0,
				        :ended, :ended, :result, 'normal', '', :known, :processor, :threads, :known, :processor,
				        :blackThreads)
				""")
			.bind("known", threads != null);
		insert = processor == null ? insert.bindNull("processor", String.class) : insert.bind("processor", processor);
		insert = threads == null ? insert.bindNull("threads", Long.class).bindNull("blackThreads", Long.class)
				: insert.bind("threads", threads).bind("blackThreads", 1L);
		insert.bind("id", game)
			.bind("tournament", tournament)
			.bind("round", round + ".1.1")
			.bind("whiteName", "Engine " + white)
			.bind("blackName", "Engine " + black)
			.bind("fen", Notation.START_FEN)
			.bind("ended", endedAt)
			.bind("result", outcome.value())
			.then()
			.block(Duration.ofSeconds(10));
		return new Pairing(round, 1, 1, white, black, Notation.START_FEN, Pairing.Status.PLAYED, outcome, "normal", game);
	}

	private static Rankings.SetupRow row(long setup, double elo, double error, int games) {
		return new Rankings.SetupRow(1, setup, "u9/pc/sf", "u9", "u9/pc", "sf", null, "SF 18",
				"AMD Ryzen 9 7950X 16-Core Processor", 16L, 1024L, elo, error, games, 0.5, false, true, null, "SF 18");
	}
}
