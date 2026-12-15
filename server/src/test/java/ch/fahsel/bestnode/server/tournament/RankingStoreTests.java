package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Variant;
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

/** What the rankings read from and write to PostgreSQL (F18 part 2). */
@SpringBootTest
class RankingStoreTests {

	/** Long before any game the other tests play, so that the window holds only this test's games. */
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
	void readsOnlyCountedGamesOfRatedTournamentsOfTheVariantInTheWindow() {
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

		List<Rankings.RatedGame> standard = store.games(Variant.STANDARD, T0, T0.plus(Duration.ofDays(180)))
			.collectList()
			.block(Duration.ofSeconds(10));
		List<Rankings.RatedGame> fischer = store.games(Variant.CHESS960, T0, T0.plus(Duration.ofDays(180)))
			.collectList()
			.block(Duration.ofSeconds(10));

		assertThat(standard).as("not the unrated, the forfeit or the game after the window")
			.extracting(Rankings.RatedGame::round, Rankings.RatedGame::whiteHalves)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(1, 2), org.assertj.core.groups.Tuple.tuple(2, 1));
		assertThat(standard.getFirst()).satisfies(game -> {
			assertThat(game.tournament()).isEqualTo(rated);
			assertThat(game.visibility()).isEqualTo(Visibility.PUBLIC);
			assertThat(game.whiteIdName()).isEqualTo("Engine u1/pc/a");
			assertThat(game.endedAt()).isEqualTo(T0);
		});
		assertThat(fischer).singleElement().satisfies(game -> assertThat(game.tournament()).isEqualTo(chess960));
		assertThat(store.fingerprint().block(Duration.ofSeconds(10))).isNotEqualTo(before);
	}

	@Test
	void keepsOneSnapshotPerSetupAndDay() {
		LocalDate day = LocalDate.parse("2001-03-02");
		String setup = "u9/pc/" + UUID.randomUUID();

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
		String best = "u8/pc/" + UUID.randomUUID();
		String other = "u8/pc/" + UUID.randomUUID();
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
		Rankings.SetupRow row = row("u9/pc/sf", 12.5, 70.0, 22);
		var ranking = new RankingController.RankingView("standard", T0, T0, T0, List.of(row),
				List.of(new Rankings.UserRow(1, "u9", "u9/pc/sf", 12.5, 70.0, false, "SF 18")),
				List.of(new RankingStore.PastRating(LocalDate.parse("2001-02-23"), "u9/pc/sf", 4.0)));
		var page = new RankingController.SetupView("standard", row,
				List.of(new RankingStore.HistoryPoint(LocalDate.parse("2001-03-02"), 12.5, 70.0, 22)),
				List.of(new RankingController.IdName("SF 18", "SF 18", T0, T0, 22)), List.of(), 1);

		assertThat(json.writeValueAsString(ranking)).contains("\"setup\":\"u9/pc/sf\"", "\"eloError\":70.0",
				"\"provisional\":false", "\"users\":[{\"place\":1,\"user\":\"u9\"",
				"\"weekAgo\":[{\"day\":\"2001-02-23\",\"setup\":\"u9/pc/sf\",\"elo\":4.0}]");
		assertThat(json.writeValueAsString(page)).contains("\"history\":[{\"day\":\"2001-03-02\",\"elo\":12.5",
				"\"idNames\":[{\"displayName\":\"SF 18\",\"idName\":\"SF 18\"", "\"otherTournaments\":1");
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

	private Pairing played(UUID tournament, int round, String white, String black, Outcome outcome, Instant endedAt) {
		UUID game = UUID.randomUUID();
		database.sql("""
				insert into game (id, tournament_id, round, white_client, white_engine, white_engine_id_name, black_client,
				                  black_engine, black_engine_id_name, start_fen, initial_ms, increment_ms, started_at,
				                  ended_at, result, termination, pgn)
				values (:id, :tournament, :round, 'pc', 'e', :whiteName, 'pc', 'e', :blackName, :fen, 30000, 0,
				        :ended, :ended, :result, 'normal', '')
				""")
			.bind("id", game)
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

	private static Rankings.SetupRow row(String setup, double elo, double error, int games) {
		return new Rankings.SetupRow(1, setup, "u9", "pc", "e", null, null, elo, error, games, 0.5, false, true, null, "e");
	}
}
