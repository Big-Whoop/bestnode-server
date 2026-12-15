package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Notation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StandingsTests {

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	@Test
	void ranksByPointsThenSonnebornBerger() {
		// a beats b, draws c, loses to d; b beats c and d; c beats d. Points: a 1.5, b 2, c 1.5, d 1.
		Standings standings = Standings.of(tournament(List.of("a", "b", "c", "d"), game("a", "b", Outcome.WHITE_WINS),
				game("a", "c", Outcome.DRAW), game("d", "a", Outcome.WHITE_WINS), game("b", "c", Outcome.WHITE_WINS),
				game("b", "d", Outcome.WHITE_WINS), game("c", "d", Outcome.WHITE_WINS)));

		assertThat(standings.standings()).extracting(Standings.Standing::entrant).containsExactly("b", "a", "c", "d");
		Standings.Standing a = standings.standings().get(1);
		Standings.Standing c = standings.standings().get(2);
		// SB a: beat b (2) + half of c (1.5/2) = 2.75; c: half of a (0.75) + beat d (1) = 1.75.
		assertThat(a.sonnebornBerger()).isEqualTo(2.75);
		assertThat(c.sonnebornBerger()).isEqualTo(1.75);
		assertThat(a.place()).isEqualTo(2);
		assertThat(a.shared()).isFalse();
		assertThat(a.wins()).isEqualTo(1);
		assertThat(a.played()).isEqualTo(3);
	}

	@Test
	void breaksATieOnSonnebornBergerByTheDirectEncounterThenByWins() {
		// Double round robin of two: a wins one game, the other is drawn... tie only if equal: a and b each win one.
		Standings direct = Standings.of(tournament(List.of("a", "b", "c"), game("a", "b", Outcome.WHITE_WINS),
				game("b", "c", Outcome.WHITE_WINS), game("c", "a", Outcome.WHITE_WINS)));
		// A cycle: all 1 point, SB 1 each, direct encounter 1 each, wins 1 each: shared first place.
		assertThat(direct.standings()).allSatisfy(standing -> {
			assertThat(standing.place()).isEqualTo(1);
			assertThat(standing.shared()).isTrue();
			assertThat(standing.directEncounter()).isEqualTo(1.0);
		});

		// a and b both 1.5 with equal Sonneborn-Berger (2.0); a beat b directly. d wins with 2.
		Standings tied = Standings.of(tournament(List.of("a", "b", "c", "d"), game("a", "b", Outcome.WHITE_WINS),
				game("a", "c", Outcome.DRAW), game("a", "d", Outcome.BLACK_WINS), game("b", "c", Outcome.WHITE_WINS),
				game("b", "d", Outcome.DRAW), game("c", "d", Outcome.DRAW)));
		assertThat(tied.standings()).extracting(Standings.Standing::entrant).containsExactly("d", "a", "b", "c");
		Standings.Standing first = tied.standings().get(1);
		Standings.Standing second = tied.standings().get(2);
		assertThat(first.points()).isEqualTo(second.points());
		assertThat(first.sonnebornBerger()).isEqualTo(second.sonnebornBerger()).isEqualTo(2.0);
		assertThat(first.place()).isEqualTo(2);
		assertThat(second.place()).isEqualTo(3);
		assertThat(second.directEncounter()).isZero();
		assertThat(first.directEncounter()).isEqualTo(1.0);
	}

	@Test
	void breaksATieThatTheDirectEncounterLeavesByWins() {
		// a and b: 2.5 points, Sonneborn-Berger 4.75, drew each other; a won two games, b one.
		Standings standings = Standings.of(tournament(List.of("a", "b", "c", "d", "e"), game("a", "b", Outcome.DRAW),
				game("a", "c", Outcome.WHITE_WINS), game("a", "d", Outcome.WHITE_WINS), game("a", "e", Outcome.BLACK_WINS),
				game("b", "c", Outcome.WHITE_WINS), game("b", "d", Outcome.DRAW), game("b", "e", Outcome.DRAW),
				game("c", "d", Outcome.WHITE_WINS), game("c", "e", Outcome.WHITE_WINS), game("d", "e", Outcome.WHITE_WINS)));

		assertThat(standings.standings()).extracting(Standings.Standing::entrant).containsExactly("a", "b", "c", "e", "d");
		assertThat(standings.standings().get(0).sonnebornBerger()).isEqualTo(standings.standings().get(1).sonnebornBerger());
		assertThat(standings.standings().get(0).directEncounter()).isEqualTo(0.5);
		assertThat(standings.standings().get(1).directEncounter()).isEqualTo(0.5);
		assertThat(standings.standings()).extracting(Standings.Standing::place).containsExactly(1, 2, 3, 4, 5);
	}

	@Test
	void countsForfeitsForPointsAndSonnebornBergerButNotAsWinsAndByesForNothing() {
		Standings standings = Standings.of(tournament(List.of("a", "b", "c"), game("a", "b", Outcome.WHITE_WINS, true),
				game("c", null, null), game("b", "c", Outcome.DRAW)));

		Standings.Standing a = standing(standings, "a");
		assertThat(a.points()).isEqualTo(1);
		assertThat(a.wins()).isZero();
		assertThat(a.played()).isEqualTo(1);
		assertThat(standing(standings, "c").points()).isEqualTo(0.5);
		assertThat(standings.crosstable().stream().filter(row -> row.entrant().equals("a")).findFirst().orElseThrow().results())
			.containsEntry("b", List.of("+"))
			.containsEntry("c", List.of());
		assertThat(standings.crosstable().stream().filter(row -> row.entrant().equals("b")).findFirst().orElseThrow().results())
			.containsEntry("a", List.of("−"))
			.containsEntry("c", List.of("½"));
	}

	@Test
	void showsBothGamesOfADoubleRoundRobinInTheCrosstable() {
		Standings standings = Standings.of(tournament(List.of("a", "b"), game("a", "b", Outcome.WHITE_WINS),
				game("b", "a", Outcome.DRAW)));

		Map<String, List<String>> a = standings.crosstable().getFirst().results();
		assertThat(standings.crosstable().getFirst().entrant()).isEqualTo("a");
		assertThat(a).containsExactly(Map.entry("b", List.of("1", "½")));
	}

	@Test
	void namesTheCrosstableByEntrantWhenOneClientRunsSeveralEngines() {
		Standings standings = Standings.of(tournament(List.of("pc/a", "pc/b"), game("pc/a", "pc/b", Outcome.WHITE_WINS)));

		assertThat(standings.crosstable()).extracting(Standings.CrossRow::entrant).containsExactly("pc/a", "pc/b");
		assertThat(standings.crosstable().getFirst().results()).containsExactly(Map.entry("pc/b", List.of("1")));
		assertThat(standings.crosstable().getLast().results()).containsExactly(Map.entry("pc/a", List.of("0")));
	}

	@Test
	void aGauntletRanksChallengersAndFieldApartWithPercentagesAndCrossesThemOnly() {
		// x and y challenge a, b and c: x beats a and b and draws c (2½ of 3), y beats a and loses to b and c (1 of 3).
		List<Entry> entries = new ArrayList<>();
		for (String client : List.of("x", "y", "a", "b", "c")) {
			String slot = client.equals("x") || client.equals("y") ? "slot-" + client : Entry.OPEN;
			entries.add(new Entry(client, null, null, entries.size() + 1, Entry.Status.ACTIVE, null, null, T0, slot));
		}
		TournamentSettings settings = new TournamentSettings("g", Format.GAUNTLET, null, null, null, null, null,
				List.of(new Slot("slot-x", null, "xavier", true), new Slot("slot-y", null, "yvonne", true)), 3, null, null,
				null, null, null, null, null, null, 1, 1);
		List<Pairing> games = List.of(game("x", "a", Outcome.WHITE_WINS), game("b", "x", Outcome.BLACK_WINS),
				game("x", "c", Outcome.DRAW), game("a", "y", Outcome.BLACK_WINS), game("y", "b", Outcome.BLACK_WINS),
				game("c", "y", Outcome.WHITE_WINS));
		List<Pairing> numbered = new ArrayList<>();
		for (int i = 0; i < games.size(); i++) {
			Pairing game = games.get(i);
			numbered.add(new Pairing(i + 1, i / 2 + 1, i % 2 + 1, game.white(), game.black(), game.startFen(), game.status(),
					game.outcome(), null, null));
		}

		Standings standings = Standings.of(new Tournament(java.util.UUID.randomUUID(), settings, TournamentStatus.RUNNING,
				T0, T0, null, entries, numbered));

		assertThat(standings.standings())
			.extracting(Standings.Standing::group, Standings.Standing::place, Standings.Standing::entrant,
					Standings.Standing::points, Standings.Standing::played)
			.containsExactly(org.assertj.core.groups.Tuple.tuple("challenger", 1, "x", 2.5, 3),
					org.assertj.core.groups.Tuple.tuple("challenger", 2, "y", 1.0, 3),
					org.assertj.core.groups.Tuple.tuple("field", 1, "c", 1.5, 2),
					org.assertj.core.groups.Tuple.tuple("field", 2, "b", 1.0, 2),
					org.assertj.core.groups.Tuple.tuple("field", 3, "a", 0.0, 2));
		assertThat(standings.standings()).extracting(Standings.Standing::directEncounter).containsOnlyNulls();
		assertThat(standing(standings, "x").percentage()).isCloseTo(83.33, org.assertj.core.data.Offset.offset(0.01));
		assertThat(standing(standings, "c").percentage()).isEqualTo(75.0);
		assertThat(standings.crosstable()).extracting(Standings.CrossRow::entrant).containsExactly("x", "y");
		assertThat(standings.crosstable().getFirst().results()).containsExactly(Map.entry("c", List.of("½")),
				Map.entry("b", List.of("1")), Map.entry("a", List.of("1")));
	}

	@Test
	void ratesOnlyCountedGamesAndSummarisesThem() {
		// a beats b on the board, c forfeits to a, b-c is aborted, b draws c; a bye for d.
		Pairing aborted = new Pairing(0, 0, 1, "b", "c", Notation.START_FEN, Pairing.Status.ABORTED, null, null, null);
		Standings standings = Standings.of(tournament(List.of("a", "b", "c", "d"), game("a", "b", Outcome.WHITE_WINS),
				game("a", "c", Outcome.WHITE_WINS, true), aborted, game("b", "c", Outcome.DRAW),
				game("d", null, null)));

		assertThat(standings.summary()).isEqualTo(new Standings.Summary(2, 1, 1, 0));
		Standings.Standing a = standing(standings, "a");
		Standings.Standing c = standing(standings, "c");
		assertThat(a.elo()).isPositive();
		assertThat(a.eloError()).isPositive();
		assertThat(c.elo()).isNotNull();
		assertThat(standing(standings, "d").elo()).isNull();
		assertThat(standing(standings, "d").eloError()).isNull();
		// Without the forfeit, a's rating rests on its one win against b only.
		Standings withoutForfeit = Standings.of(tournament(List.of("a", "b", "c", "d"),
				game("a", "b", Outcome.WHITE_WINS), game("b", "c", Outcome.DRAW)));
		assertThat(a.elo()).isEqualTo(standing(withoutForfeit, "a").elo());
	}

	@Test
	void givesLosToTheNextPlaceAndNoneToTheLast() {
		Standings standings = Standings.of(tournament(List.of("a", "b", "c"), game("a", "b", Outcome.WHITE_WINS),
				game("b", "c", Outcome.WHITE_WINS), game("a", "c", Outcome.DRAW)));

		assertThat(standings.standings()).extracting(Standings.Standing::entrant).containsExactly("a", "b", "c");
		assertThat(standings.standings().get(0).losNext()).isBetween(0.5, 1.0);
		assertThat(standings.standings().get(2).losNext()).isNull();
	}

	@Test
	void hasNoRatingsBeforeTheFirstCountedGame() {
		Standings standings = Standings.of(tournament(List.of("a", "b")));

		assertThat(standings.summary()).isEqualTo(new Standings.Summary(0, 0, 0, 0));
		assertThat(standings.standings()).allSatisfy(standing -> {
			assertThat(standing.elo()).isNull();
			assertThat(standing.losNext()).isNull();
		});
	}

	@Test
	void computesSixtyFourEntriesAndADoubleRoundRobinQuickly() {
		List<String> entrants = new ArrayList<>();
		for (int i = 0; i < 64; i++) {
			entrants.add("e" + i);
		}
		List<Pairing> games = new ArrayList<>();
		Outcome[] outcomes = Outcome.values();
		int seed = 7;
		for (int i = 0; i < 64; i++) {
			for (int j = i + 1; j < 64; j++) {
				for (String[] sides : List.of(new String[] { "e" + i, "e" + j }, new String[] { "e" + j, "e" + i })) {
					seed = seed * 1103515245 + 12345;
					games.add(game(sides[0], sides[1], outcomes[Math.floorMod(seed >> 8, 3)]));
				}
			}
		}
		Tournament tournament = tournament(entrants, games.toArray(Pairing[]::new));
		assertThat(tournament.pairings()).hasSize(4032);

		long best = Long.MAX_VALUE;
		Standings standings = null;
		for (int run = 0; run < 5; run++) {
			long start = System.nanoTime();
			standings = Standings.of(tournament);
			best = Math.min(best, (System.nanoTime() - start) / 1_000_000);
		}

		assertThat(standings.standings()).allSatisfy(standing -> assertThat(standing.elo()).isNotNull());
		assertThat(best).as("best of five, in ms").isLessThan(50);
	}

	@Test
	void countsAdjudicatedGamesAndNotInterruptedOnes() {
		Pairing adjudicated = new Pairing(0, 0, 1, "a", "b", Notation.START_FEN, Pairing.Status.PLAYED,
				Outcome.WHITE_WINS, "adjudication", null);
		Pairing interrupted = new Pairing(0, 0, 1, "b", "a", Notation.START_FEN, Pairing.Status.INTERRUPTED, null,
				null, null);
		Standings standings = Standings.of(tournament(List.of("a", "b"), adjudicated, interrupted));

		assertThat(standings.summary()).isEqualTo(new Standings.Summary(1, 1, 0, 0));
		assertThat(standing(standings, "a").elo()).isPositive();
	}

	@Test
	void showsTheDefaultTiebreaksOfARoundRobinAsColumnsWithTheirValues() {
		Standings standings = Standings.of(tournament(List.of("a", "b", "c"), game("a", "b", Outcome.WHITE_WINS),
				game("b", "c", Outcome.DRAW)));

		assertThat(standings.tiebreaks()).extracting(Standings.Column::key)
			.containsExactly("sonneborn-berger", "direct-encounter", "wins");
		assertThat(standings.tiebreaks().getFirst().label()).isEqualTo("SB");
		Standings.Standing a = standing(standings, "a");
		assertThat(a.tiebreaks()).containsExactly(a.sonnebornBerger(), a.directEncounter(), (double) a.wins());
	}

	@Test
	void ordersByTheChosenTiebreaksInTheirOrder() {
		// a beats c, loses to d, draws b; b draws a, c and d; c beats d: everyone has 1.5 points and 2.25 SB
		Pairing[] games = { game("a", "c", Outcome.WHITE_WINS), game("d", "a", Outcome.WHITE_WINS),
				game("a", "b", Outcome.DRAW), game("b", "c", Outcome.DRAW), game("b", "d", Outcome.DRAW),
				game("c", "d", Outcome.WHITE_WINS) };
		List<String> entrants = List.of("a", "b", "c", "d");
		Standings bySb = Standings.of(tournament(List.of(Tiebreak.SONNEBORN_BERGER), entrants, games));
		Standings byWins = Standings.of(tournament(List.of(Tiebreak.WINS), entrants, games));

		// on Sonneborn-Berger all are tied
		assertThat(standing(bySb, "a").points()).isEqualTo(standing(bySb, "b").points());
		assertThat(standing(bySb, "a").place()).isEqualTo(standing(bySb, "b").place());
		// on wins a (1) is above b (0)
		assertThat(standing(byWins, "a").place()).isLessThan(standing(byWins, "b").place());
		assertThat(byWins.tiebreaks()).extracting(Standings.Column::key).containsExactly("wins");
		assertThat(standing(byWins, "a").tiebreaks()).containsExactly(1.0);
	}

	@Test
	void anEmptyListSharesEveryTieOnPoints() {
		Standings standings = Standings.of(tournament(List.of(), List.of("a", "b", "c"), game("a", "b", Outcome.WHITE_WINS),
				game("b", "c", Outcome.WHITE_WINS), game("c", "a", Outcome.WHITE_WINS)));

		assertThat(standings.tiebreaks()).isEmpty();
		assertThat(standings.standings()).allSatisfy(standing -> {
			assertThat(standing.place()).isEqualTo(1);
			assertThat(standing.shared()).isTrue();
			assertThat(standing.tiebreaks()).isEmpty();
		});
	}

	@Test
	void computesEveryTiebreakWithAByeAForfeitAndBlackGames() {
		// rounds 1 to 5: a beats b; c and d draw; a wins against c by forfeit; d has a bye; b beats d.
		// Points: a 2, b 1, c 0.5, d 0.5.
		List<Tiebreak> all = List.of(Tiebreak.BUCHHOLZ, Tiebreak.BUCHHOLZ_CUT_1, Tiebreak.MEDIAN_BUCHHOLZ,
				Tiebreak.PROGRESSIVE, Tiebreak.KOYA);
		Pairing[] games = { game("a", "b", Outcome.WHITE_WINS), game("c", "d", Outcome.DRAW),
				game("a", "c", Outcome.WHITE_WINS, true), game("d", null, null), game("b", "d", Outcome.WHITE_WINS) };
		List<String> entrants = List.of("a", "b", "c", "d");
		Standings standings = Standings.of(tournament(all, entrants, games));

		// a: terms b 1 and its forfeit win as its own 2: BH 3, cut 1 drops the forfeit term: 1, median drops both ends: 0
		assertThat(standing(standings, "a").tiebreaks()).containsExactly(3.0, 1.0, 0.0, 8.0, 1.0);
		// b: terms a 2 and d 0.5: BH 2.5, cut 1: 2, median: 0; running 0, 0, 0, 0, 1: 1; Koya: lost to a: 0
		assertThat(standing(standings, "b").tiebreaks()).containsExactly(2.5, 2.0, 0.0, 1.0, 0.0);
		// d: terms c 0.5, its bye as its own 0.5, b 1: BH 2, cut 1 drops the bye: 1.5, median: 0.5;
		// running 0, 0.5, 0.5, 0.5, 0.5: 2; Koya: lost to b, who scored half: 0
		assertThat(standing(standings, "d").tiebreaks()).containsExactly(2.0, 1.5, 0.5, 2.0, 0.0);

		Standings black = Standings.of(tournament(List.of(Tiebreak.WINS_BLACK, Tiebreak.GAMES_BLACK), entrants, games));
		assertThat(standing(black, "d").tiebreaks()).containsExactly(0.0, 2.0);
		// c's black game was a forfeit, which is no game on the board
		assertThat(standing(black, "c").tiebreaks()).containsExactly(0.0, 0.0);
	}

	@Test
	void theDirectEncounterTakesTheEntriesTiedOnEveryTiebreakBeforeIt() {
		// a and b have 1.5 points and 1 win each, a beat b; c has 1 point, d 2
		Pairing[] games = { game("a", "b", Outcome.WHITE_WINS), game("c", "a", Outcome.WHITE_WINS),
				game("a", "d", Outcome.DRAW), game("b", "c", Outcome.WHITE_WINS), game("b", "d", Outcome.DRAW),
				game("d", "c", Outcome.WHITE_WINS) };
		Standings standings = Standings.of(tournament(List.of(Tiebreak.WINS, Tiebreak.DIRECT_ENCOUNTER),
				List.of("a", "b", "c", "d"), games));

		assertThat(standing(standings, "a").tiebreaks()).containsExactly(1.0, 1.0);
		assertThat(standing(standings, "b").tiebreaks()).containsExactly(1.0, 0.0);
		assertThat(standing(standings, "a").place()).isLessThan(standing(standings, "b").place());
	}

	@Test
	void countsOneBuchholzTermPerEncounterAndAWithdrawnOpponentWithItsPoints() {
		// Two games per encounter in rounds 1 and 2 (the second cycle). a beats b twice in round 1, once with Black,
		// and draws both in round 2. c draws w and wins the return by forfeit, then wins both games of round 2 by
		// forfeit: w was withdrawn. Points: a 3, b 1, c 3.5, w 0.5.
		List<Pairing> pairings = List.of(
				pairing(1, 1, 1, "a", "b", Outcome.WHITE_WINS, false), pairing(1, 1, 2, "b", "a", Outcome.BLACK_WINS, false),
				pairing(1, 2, 1, "c", "w", Outcome.DRAW, false), pairing(1, 2, 2, "w", "c", Outcome.BLACK_WINS, true),
				pairing(2, 1, 1, "a", "b", Outcome.DRAW, false), pairing(2, 1, 2, "b", "a", Outcome.DRAW, false),
				pairing(2, 2, 1, "c", "w", Outcome.WHITE_WINS, true), pairing(2, 2, 2, "w", "c", Outcome.BLACK_WINS, true));
		List<Tiebreak> chosen = List.of(Tiebreak.BUCHHOLZ, Tiebreak.BUCHHOLZ_CUT_1, Tiebreak.WINS_BLACK,
				Tiebreak.GAMES_BLACK);
		Tournament tournament = asIs(BergerTests.settings(Format.ROUND_ROBIN, List.of()).withTiebreaks(chosen),
				List.of("a", "b", "c", "w"), Set.of("w"), pairings);

		Standings standings = Standings.of(tournament);

		// a: one term per encounter, b's 1 point twice (not four times): 2; with Black it won one and played two
		assertThat(standing(standings, "a").tiebreaks()).containsExactly(2.0, 1.0, 1.0, 2.0);
		// b: a's 3 points twice
		assertThat(standing(standings, "b").tiebreaks()).containsExactly(6.0, 3.0, 0.0, 2.0);
		// c: round 1 had a game on the board, so w's 0.5; round 2 was won by forfeit only, so c's own 3.5, cut first
		assertThat(standing(standings, "c").tiebreaks()).containsExactly(4.0, 0.5, 0.0, 0.0);
		// w, withdrawn, lost its forfeits: c's points in both terms
		assertThat(standing(standings, "w").tiebreaks()).containsExactly(7.0, 3.5, 0.0, 1.0);
		assertThat(standing(standings, "w").withdrawn()).isTrue();
	}

	@Test
	void aRoundRobinStoredBeforeF38KeepsItsStandings() {
		// the settings column as F37 and earlier wrote it, without tiebreaks
		String stored = """
				{"name":"Old","format":"round-robin","initialMs":60000,"incrementMs":1000,"multiPv":1,"ponder":false,
				 "startFens":[],"roundMode":"round-by-round","gamesPerEncounter":1,"cycles":1}""";
		TournamentSettings old = tools.jackson.databind.json.JsonMapper.builder().build()
			.readValue(stored, TournamentSettings.class);
		// d 2; a and b 1.5 with Sonneborn-Berger 2.0, a beat b; c 1: the places F04 gave
		Pairing[] games = { game("a", "b", Outcome.WHITE_WINS), game("a", "c", Outcome.DRAW),
				game("a", "d", Outcome.BLACK_WINS), game("b", "c", Outcome.WHITE_WINS), game("b", "d", Outcome.DRAW),
				game("c", "d", Outcome.DRAW) };

		Standings standings = Standings.of(tournament(old, List.of("a", "b", "c", "d"), games));

		assertThat(old.tiebreaks()).isNull();
		assertThat(standings.standings()).extracting(Standings.Standing::entrant, Standings.Standing::place,
				Standings.Standing::sonnebornBerger, Standings.Standing::directEncounter, Standings.Standing::wins)
			.containsExactly(org.assertj.core.groups.Tuple.tuple("d", 1, 2.75, null, 1),
					org.assertj.core.groups.Tuple.tuple("a", 2, 2.0, 1.0, 1),
					org.assertj.core.groups.Tuple.tuple("b", 3, 2.0, 0.0, 1),
					org.assertj.core.groups.Tuple.tuple("c", 4, 1.75, null, 0));
		assertThat(standings.tiebreaks()).extracting(Standings.Column::key)
			.containsExactly("sonneborn-berger", "direct-encounter", "wins");
	}

	@Test
	void refusesMoreThanFiveOrRepeatedTiebreaks() {
		TournamentSettings settings = BergerTests.settings(Format.ROUND_ROBIN, List.of());
		TournamentProperties properties = new TournamentProperties(64, 10_000);
		List<Tiebreak> six = List.of(Tiebreak.SONNEBORN_BERGER, Tiebreak.WINS, Tiebreak.BUCHHOLZ, Tiebreak.KOYA,
				Tiebreak.PROGRESSIVE, Tiebreak.GAMES_BLACK);

		assertThat(settings.withTiebreaks(six).problem(properties)).hasValueSatisfying(
				failure -> assertThat(failure.field()).isEqualTo("tiebreaks"));
		assertThat(settings.withTiebreaks(List.of(Tiebreak.WINS, Tiebreak.WINS)).problem(properties)).hasValueSatisfying(
				failure -> assertThat(failure.field()).isEqualTo("tiebreaks"));
		assertThat(settings.withTiebreaks(List.of()).problem(properties)).isEmpty();
		assertThat(settings.withTiebreaks(six.subList(0, 5)).problem(properties)).isEmpty();
	}

	@Test
	void settingsWithoutTiebreaksTakeTheirFormatsDefault() {
		TournamentSettings stored = BergerTests.settings(Format.GAUNTLET, List.of()).withTiebreaks(null);

		assertThat(stored.tiebreakOrder()).containsExactly(Tiebreak.SONNEBORN_BERGER, Tiebreak.WINS);
		assertThat(BergerTests.settings(Format.ROUND_ROBIN, List.of()).tiebreaks())
			.containsExactly(Tiebreak.SONNEBORN_BERGER, Tiebreak.DIRECT_ENCOUNTER, Tiebreak.WINS);
	}

	private static Standings.Standing standing(Standings standings, String client) {
		return standings.standings().stream().filter(standing -> standing.entrant().equals(client)).findFirst().orElseThrow();
	}

	private static Pairing game(String white, String black, Outcome outcome) {
		return game(white, black, outcome, false);
	}

	private static Pairing game(String white, String black, Outcome outcome, boolean forfeit) {
		Pairing.Status status = black == null ? Pairing.Status.BYE
				: forfeit ? Pairing.Status.FORFEIT : Pairing.Status.PLAYED;
		return new Pairing(0, 0, 1, white, black, Notation.START_FEN, status, outcome, null, null);
	}

	private static Pairing pairing(int round, int board, int game, String white, String black, Outcome outcome,
			boolean forfeit) {
		return new Pairing(round, board, game, white, black, Notation.START_FEN,
				forfeit ? Pairing.Status.FORFEIT : Pairing.Status.PLAYED, outcome, null, null);
	}

	/** A tournament with its pairings as given, rounds and all, and the named entries withdrawn. */
	private static Tournament asIs(TournamentSettings settings, List<String> entrants, Set<String> withdrawn,
			List<Pairing> pairings) {
		List<Entry> entries = new ArrayList<>();
		for (int i = 0; i < entrants.size(); i++) {
			Entry entry = new Entry(entrants.get(i), null, null, i + 1, Entry.Status.ACTIVE, null, null, T0, null);
			entries.add(withdrawn.contains(entrants.get(i)) ? entry.withdrawn("gone", T0) : entry);
		}
		return new Tournament(java.util.UUID.randomUUID(), settings, TournamentStatus.RUNNING, T0, T0, null, entries,
				pairings);
	}

	private static Tournament tournament(List<String> entrants, Pairing... games) {
		return tournament(BergerTests.settings(Format.ROUND_ROBIN, List.of()), entrants, games);
	}

	private static Tournament tournament(List<Tiebreak> tiebreaks, List<String> entrants, Pairing... games) {
		return tournament(BergerTests.settings(Format.ROUND_ROBIN, List.of()).withTiebreaks(tiebreaks), entrants, games);
	}

	private static Tournament tournament(TournamentSettings settings, List<String> entrants, Pairing... games) {
		List<Entry> entries = new ArrayList<>();
		for (int i = 0; i < entrants.size(); i++) {
			String[] parts = entrants.get(i).split("/", 2);
			entries.add(new Entry(parts[0], parts.length > 1 ? parts[1] : null, null, i + 1, Entry.Status.ACTIVE, null, null,
					T0, null));
		}
		List<Pairing> numbered = new ArrayList<>();
		for (int i = 0; i < games.length; i++) {
			Pairing game = games[i];
			numbered.add(new Pairing(i + 1, 1, 1, game.white(), game.black(), game.startFen(), game.status(),
					game.outcome(), game.termination(), null));
		}
		return new Tournament(java.util.UUID.randomUUID(), settings,
				TournamentStatus.RUNNING, T0, T0, null, entries, numbered);
	}
}
