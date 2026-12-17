package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Swiss tournaments (F36): settings, seeding, rounds paired while the tournament runs, byes and withdrawals. */
class SwissTournamentsTests {

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

	private final AtomicInteger ids = new AtomicInteger();

	private Tournaments tournaments = tournaments(new TournamentProperties(64, 10_000));

	private final Clients clients = new Clients();

	@Test
	void validatesTheSwissSettingsAndDropsThemFromOtherFormats() {
		assertRefused(create(swiss("a", 2, RoundMode.ROUND_BY_ROUND, null)), "cycles");
		assertRefused(create(swiss("b", 1, RoundMode.AVAILABLE_OPPONENTS, null)), "roundMode");
		assertRefused(create(swiss("c", 1, null, 31)), "swiss.rounds");
		assertRefused(create(swiss("d", 1, null, 0)), "swiss.rounds");

		TournamentSettings created = view(create(swiss("e", null, null, null))).settings();
		assertThat(created.format()).isEqualTo(Format.SWISS);
		assertThat(created.seeding()).isEqualTo(Seeding.RANKING);
		assertThat(created.swiss()).isEqualTo(new Swiss(null));
		assertThat(created.roundMode()).isEqualTo(RoundMode.ROUND_BY_ROUND);
		assertThat(created.tiebreakOrder()).containsExactly(Tiebreak.BUCHHOLZ_CUT_1, Tiebreak.BUCHHOLZ,
				Tiebreak.SONNEBORN_BERGER, Tiebreak.DIRECT_ENCOUNTER, Tiebreak.WINS);

		TournamentSettings roundRobin = view(create(settings("f", Format.ROUND_ROBIN, null, null, Seeding.SLOTS,
				new Swiss(5)))).settings();
		assertThat(roundRobin.swiss()).isNull();
		assertThat(roundRobin.seeding()).isNull();
	}

	@Test
	void theDefaultRoundsAreLogTwoPlusTwoAndNeverMoreThanEntriesMinusOne() {
		assertThat(new Swiss(null).roundsFor(32)).isEqualTo(7);
		assertThat(new Swiss(null).roundsFor(20)).isEqualTo(7);
		assertThat(new Swiss(null).roundsFor(40)).isEqualTo(8);
		assertThat(new Swiss(null).roundsFor(5)).isEqualTo(4);
		assertThat(new Swiss(7).roundsFor(5)).isEqualTo(4);
		assertThat(new Swiss(3).roundsFor(9)).isEqualTo(3);
	}

	@Test
	void ninePlayFourRoundsEachPairedWhenTheOneBeforeIsDone() {
		List<String> names = names(9);
		lobby(names);
		UUID id = view(create(swiss("Friday", null, null, 4))).id();
		enter(id, names);

		Effects started = tournaments.start(id, YOLO, T0);

		assertThat(started.failure()).isNull();
		TournamentView view = view(tournaments.view(id));
		assertThat(view.entries()).extracting(EntryView::seed).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7, 8, 9);
		assertThat(view.games()).allMatch(pairing -> pairing.round() == 1).hasSize(5);
		assertThat(view.games()).filteredOn(Pairing::bye).singleElement()
			.satisfies(bye -> assertThat(seedOf(view, bye.white())).isEqualTo(9));

		List<GameSetup> playing = new ArrayList<>(started.launches.stream().map(Effects.Launch::setup).toList());
		Set<String> met = new HashSet<>();
		Set<String> byes = new HashSet<>();
		for (int round = 1; round <= 4; round++) {
			TournamentView now = view(tournaments.view(id));
			int current = round;
			assertThat(now.games()).as("only the rounds up to " + round).allMatch(pairing -> pairing.round() <= current);
			for (Pairing pairing : now.games().stream().filter(pairing -> pairing.round() == current).toList()) {
				if (pairing.bye()) {
					assertThat(byes.add(pairing.white())).as("a second bye").isTrue();
				}
				else {
					assertThat(met.add(key(pairing.white(), pairing.black()))).as("a repeat").isTrue();
				}
			}
			// every game but the last of the round ends: the next round is not paired yet
			while (playing.size() > 1) {
				playing.addAll(tournaments.gameEnded(won(playing.removeFirst()), T0).launches.stream()
					.map(Effects.Launch::setup)
					.toList());
			}
			assertThat(view(tournaments.view(id)).games()).allMatch(pairing -> pairing.round() <= current);
			playing.addAll(tournaments.gameEnded(won(playing.removeFirst()), T0).launches.stream()
				.map(Effects.Launch::setup)
				.toList());
		}

		TournamentView finished = view(tournaments.view(id));
		assertThat(finished.status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(finished.games()).extracting(Pairing::round).containsOnly(1, 2, 3, 4);
		Standings standings = finished.standings();
		// the four byes scored a won encounter each, without a game or a win
		String firstBye = finished.games().stream().filter(pairing -> pairing.bye() && pairing.round() == 1)
			.findFirst()
			.orElseThrow()
			.white();
		Standings.Standing byeStanding = standings.standings().stream()
			.filter(standing -> standing.entrant().equals(firstBye))
			.findFirst()
			.orElseThrow();
		assertThat(byeStanding.played()).isEqualTo(3);
		assertThat(byeStanding.points()).isEqualTo(byeStanding.wins() + 1.0);
		assertThat(standings.standings().stream().mapToDouble(Standings.Standing::points).sum()).isEqualTo(4 * 4 + 4);
	}

	@Test
	void aWithdrawnEntryIsNoLongerPaired() {
		List<String> names = names(6);
		lobby(names);
		UUID id = view(create(swiss("Early leave", null, null, 3))).id();
		enter(id, names);
		Effects started = tournaments.start(id, YOLO, T0);
		String leaving = started.launches.getFirst().setup().white().client() + "/engine";

		assertThat(tournaments.remove(id, leaving, YOLO, T0).failure()).isNull();
		List<GameSetup> playing = new ArrayList<>(started.launches.stream().map(Effects.Launch::setup).toList());
		while (!playing.isEmpty()) {
			playing.addAll(tournaments.gameEnded(won(playing.removeFirst()), T0).launches.stream()
				.map(Effects.Launch::setup)
				.toList());
		}

		TournamentView finished = view(tournaments.view(id));
		assertThat(finished.status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(finished.games()).filteredOn(pairing -> pairing.round() > 1)
			.noneMatch(pairing -> pairing.involves(leaving));
		// five left: one bye per later round
		assertThat(finished.games()).filteredOn(pairing -> pairing.round() > 1 && pairing.bye()).hasSize(2);
	}

	@Test
	void seedsByTheRankingWithTheUnratedAfterThemOrByTheSlots() {
		List<String> names = names(4);
		lobby(names);
		tournaments.ratings((variant, entrant, version, features) -> Map.of("e3/engine", 1500.0, "e2/engine", 1400.0).get(entrant));
		UUID ranked = view(create(swiss("Ranked", null, null, 2))).id();
		enter(ranked, names);

		assertThat(tournaments.start(ranked, YOLO, T0).failure()).isNull();

		TournamentView view = view(tournaments.view(ranked));
		assertThat(seedOf(view, "e3/engine")).isEqualTo(1);
		assertThat(seedOf(view, "e2/engine")).isEqualTo(2);
		assertThat(List.of(seedOf(view, "e1/engine"), seedOf(view, "e4/engine"))).containsExactlyInAnyOrder(3, 4);
		// round 1: 1 against 3, 2 against 4, the higher seed White on board 1
		assertThat(view.games()).filteredOn(pairing -> pairing.board() == 1)
			.singleElement()
			.satisfies(pairing -> assertThat(pairing.white()).isEqualTo("e3/engine"));
	}

	@Test
	void refusesASwissAboveTheGameLimitWithItsUpperBound() {
		tournaments = tournaments(new TournamentProperties(64, 15));
		List<String> names = names(9);
		lobby(names);
		UUID id = view(create(swiss("Big", null, null, 4))).id();
		enter(id, names);

		Effects refused = tournaments.start(id, YOLO, T0);

		assertThat(refused.failure().reason()).contains("16 games");
	}

	@Test
	void autoJoinTakesASwissOnlyForCriteriaThatNameItOrNoFormat() {
		var settings = swiss("Auto", null, null, 3).withDefaults(new TournamentProperties(64, 10_000));
		assertThat(AutoJoins.formatName(settings.format())).isEqualTo("swiss");
		assertThat(AutoJoins.mismatch(formats(List.of("round-robin")), settings, "alice")).contains("not a format it plays");
		assertThat(AutoJoins.mismatch(formats(List.of("round-robin", "swiss")), settings, "alice")).isEmpty();
		assertThat(AutoJoins.mismatch(formats(null), settings, "alice")).isEmpty();
	}

	private static AutoJoin formats(List<String> formats) {
		return new AutoJoin(null, null, null, null, null, formats, null, null);
	}

	@Test
	void theFirstByeScoresAWonEncounterOfTwoGamesAndALaterOneNothing() {
		var settings = swiss("Pairs", null, null, null).withDefaults(new TournamentProperties(64, 10_000));
		settings = new TournamentSettings(settings.name(), settings.format(), settings.initialMs(), settings.incrementMs(),
				settings.multiPv(), settings.ponder(), settings.visibility(), settings.slots(), settings.openSlots(),
				settings.startFens(), settings.roundMode(), settings.variant(), settings.chess960Positions(),
				settings.adjudication(), settings.followWaitSeconds(), settings.openings(), settings.positionsPer(), 2,
				settings.cycles(), settings.maxParallel(), settings.rated(), settings.autoJoin(), settings.startsAt(),
				settings.tiebreaks(), settings.dfrcPositions(), settings.chess960Draw(), settings.timeControl(),
				settings.timeOdds(), settings.seeding(), settings.swiss());
		List<Entry> entries = List.of(entry("a", 1), entry("b", 2), entry("c", 3));
		List<Pairing> pairings = List.of(bye(1, 2, 1, "c"), bye(1, 2, 2, "c"), bye(2, 2, 1, "c"), bye(2, 2, 2, "c"));
		var tournament = new Tournament(UUID.randomUUID(), settings, TournamentStatus.RUNNING, T0, T0, null, entries,
				pairings);

		assertThat(Standings.swissByes(tournament)).containsExactlyEntriesOf(Map.of("c/engine", 2));
		assertThat(Standings.of(tournament).standings()).filteredOn(standing -> standing.entrant().equals("c/engine"))
			.singleElement()
			.satisfies(standing -> {
				assertThat(standing.points()).isEqualTo(2.0);
				assertThat(standing.played()).isZero();
			});
	}

	@Test
	void anEntryWaitingForTheNextRoundKeepsItsRoomOnItsClient() {
		// box has room for one game; its engine a plays the Swiss, its engine b may join another tournament
		clients.connect("box", Fakes.limits(2, 1), Fakes.engine("a", "A 1", 500, true),
				Fakes.engine("b", "B 1", 500, true));
		List<String> names = names(3);
		lobby(names);
		UUID swiss = view(create(swiss("Swiss", null, null, 3))).id();
		assertThat(tournaments.enter(swiss, YOLO, null, "box", "a", T0).failure()).isNull();
		enter(swiss, names);
		List<GameSetup> playing = new ArrayList<>(tournaments.start(swiss, YOLO, T0).launches.stream()
			.map(Effects.Launch::setup)
			.toList());

		// a's games of round 1 end while the other board still plays: round 2 is not paired yet
		while (playing.stream().anyMatch(setup -> setup.white().client().equals("box")
				|| setup.black().client().equals("box"))) {
			GameSetup boxGame = playing.stream()
				.filter(setup -> setup.white().client().equals("box") || setup.black().client().equals("box"))
				.findFirst()
				.orElseThrow();
			playing.remove(boxGame);
			playing.addAll(tournaments.gameEnded(won(boxGame), T0).launches.stream().map(Effects.Launch::setup).toList());
		}
		assertThat(view(tournaments.view(swiss)).games()).allMatch(pairing -> pairing.round() == 1);
		Presence presence = (Presence) tournaments.presence().reply();
		assertThat(presence.reservations()).filteredOn(reservation -> reservation.client().equals("box"))
			.singleElement()
			.satisfies(reservation -> assertThat(reservation.waitsFor()).isEqualTo("next-round"));

		// so b cannot take that room in another tournament, which would block both once round 2 is paired (F22)
		UUID other = view(create(settings("Other", Format.ROUND_ROBIN, null, null, null, null))).id();
		Effects refused = tournaments.enter(other, YOLO, null, "box", "b", T0);
		assertThat(refused.failure()).isNotNull();
		assertThat(refused.failure().reason()).contains("box cannot carry one more game per entry");
	}

	private static Entry entry(String client, int number) {
		return new Entry(client, "engine", null, number, Entry.Status.ACTIVE, null, null, T0, null);
	}

	private static Pairing bye(int round, int board, int game, String client) {
		return new Pairing(round, board, game, client + "/engine", null, null, Pairing.Status.BYE, null, null, null);
	}

	private static int seedOf(TournamentView view, String entrant) {
		return view.entries().stream().filter(entry -> entry.id().equals(entrant)).findFirst().orElseThrow().seed();
	}

	private static String key(String a, String b) {
		return a.compareTo(b) < 0 ? a + " " + b : b + " " + a;
	}

	private static List<String> names(int count) {
		return IntStream.rangeClosed(1, count).mapToObj(i -> "e" + i).toList();
	}

	private void lobby(List<String> names) {
		tournaments.lobby(clients.connect(names.toArray(String[]::new)).lobby(), T0);
	}

	private void enter(UUID id, List<String> names) {
		for (String name : names) {
			assertThat(tournaments.enter(id, YOLO, null, name, "engine", T0).failure()).isNull();
		}
	}

	private Tournaments tournaments(TournamentProperties properties) {
		return new Tournaments(List.of(), properties, () -> new UUID(0, ids.incrementAndGet()), new Effects());
	}

	private Effects create(TournamentSettings settings) {
		return tournaments.create(settings, YOLO, T0);
	}

	private static TournamentSettings swiss(String name, Integer cycles, RoundMode mode, Integer rounds) {
		return settings(name, Format.SWISS, cycles, mode, null, rounds == null ? null : new Swiss(rounds));
	}

	private static TournamentSettings settings(String name, Format format, Integer cycles, RoundMode mode,
			Seeding seeding, Swiss swiss) {
		return new TournamentSettings(name, format, null, null, null, null, null, null, 64, null, mode, null, null, null,
				null, null, null, null, cycles, null, null, null, null, null, null, null, null, null, seeding, swiss);
	}

	private static FinishedGame won(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}

	private static void assertRefused(Effects effects, String field) {
		assertThat(effects.failure()).isNotNull();
		assertThat(effects.failure().status()).isEqualTo(400);
		assertThat(effects.failure().field()).isEqualTo(field);
	}
}
