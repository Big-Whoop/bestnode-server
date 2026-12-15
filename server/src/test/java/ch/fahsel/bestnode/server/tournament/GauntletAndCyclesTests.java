package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.account.Account;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Gauntlet tournaments, games per encounter and cycles (F17). */
class GauntletAndCyclesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-13T22:00:00Z");

	private static final Account ALICE = new Account(UUID.randomUUID(), "alice", "alice@example.org", false);

	private static final Account BOB = new Account(UUID.randomUUID(), "bob", "bob@example.org", false);

	private static final Account CAROL = new Account(UUID.randomUUID(), "carol", "carol@example.org", false);

	private static final Account DAVE = new Account(UUID.randomUUID(), "dave", "dave@example.org", false);

	private final AtomicInteger ids = new AtomicInteger();

	private final Clients clients = new Clients();

	private Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()),
			new Effects());

	// Settings

	@Test
	void defaultsValidationAndTheFormatBeforeF17() {
		TournamentSettings defaults = settings(null, null, null).withDefaults(PROPERTIES);
		assertThat(defaults.format()).isEqualTo(Format.ROUND_ROBIN);
		assertThat(defaults.gamesPerEncounter()).isEqualTo(1);
		assertThat(defaults.cycles()).isEqualTo(1);

		assertThat(problem(settings(Format.ROUND_ROBIN, 3, 1))).isEqualTo("gamesPerEncounter");
		assertThat(problem(settings(Format.ROUND_ROBIN, 1, 0))).isEqualTo("cycles");
		assertThat(problem(settings(Format.ROUND_ROBIN, 1, 101))).isEqualTo("cycles");
		assertThat(problem(settings(Format.GAUNTLET, 2, 100))).isNull();

		TournamentSettings old = settings(Format.DOUBLE_ROUND_ROBIN, null, null);
		assertThat(old.format()).as("read as round robin").isEqualTo(Format.ROUND_ROBIN);
		assertThat(old.encounterGames()).isEqualTo(2);
		assertThat(old.cycleCount()).isEqualTo(1);
		assertThat(old.withDefaults(PROPERTIES).gamesPerEncounter()).isEqualTo(2);
		TournamentSettings stored = new TournamentSettings("old", Format.ROUND_ROBIN, 60_000L, 1_000L, 1, false, null,
				null, 0, List.of(), null);
		assertThat(stored.encounterGames()).isEqualTo(1);
		assertThat(stored.cycleCount()).isEqualTo(1);
	}

	@Test
	void aGauntletNeedsAFieldAndARoundRobinDropsTheChallengerMark() {
		connect("alice/pc", "alice/server");
		Slot challenger = engine("alice/pc", true);
		Effects onlyChallengers = tournaments.create(gauntlet("G", List.of(challenger), 0, 1, 1), ALICE, T0);
		assertThat(onlyChallengers.failure().field()).isEqualTo("slots");

		UUID id = create(ALICE, new TournamentSettings("RR", Format.ROUND_ROBIN, null, null, null, null, null,
				List.of(challenger, engine("alice/server", false)), 0, null, null));
		assertThat(view(tournaments.view(id)).settings().slots()).allMatch(slot -> slot.challenger() == null);
	}

	// One cycle

	@Test
	void roundRobinCyclesRepeatTheBergerTableWithColoursSwappedInEvenCycles() {
		for (int n = 2; n <= 9; n++) {
			for (int games = 1; games <= 2; games++) {
				for (int cycles = 1; cycles <= 3; cycles++) {
					List<String> players = players("p", n);
					List<Pairing> pairings = Schedule.pairings(players, Set.of(),
							settings(Format.ROUND_ROBIN, games, cycles).withDefaults(PROPERTIES), new SecureRandom(),
							List.of());
					List<Pairing> played = pairings.stream().filter(pairing -> !pairing.bye()).toList();
					int perCycle = n % 2 == 1 ? n : n - 1;
					assertThat(pairings).extracting(Pairing::round).containsOnly(rounds(perCycle * cycles));
					assertThat(played).hasSize(n * (n - 1) / 2 * games * cycles);
					Map<Set<String>, Integer> meetings = new HashMap<>();
					played.forEach(pairing -> meetings.merge(Set.of(pairing.white(), pairing.black()), 1, Integer::sum));
					assertThat(meetings).hasSize(n * (n - 1) / 2);
					assertThat(meetings.values()).containsOnly(games * cycles);
					nobodyTwiceInARound(pairings);
					for (Pairing pairing : played) {
						if (pairing.round() <= perCycle || pairing.game() != 1) {
							continue;
						}
						int cycle = (pairing.round() - 1) / perCycle + 1;
						Pairing first = pairings.stream()
							.filter(each -> each.round() == (pairing.round() - 1) % perCycle + 1
									&& each.board() == pairing.board() && each.game() == 1)
							.findFirst()
							.orElseThrow();
						boolean swapped = cycle % 2 == 0;
						assertThat(pairing.white()).isEqualTo(swapped ? first.black() : first.white());
						assertThat(pairing.black()).isEqualTo(swapped ? first.white() : first.black());
					}
				}
			}
		}
	}

	@Test
	void aGauntletMeetsEveryFieldEngineOncePerCycleAndNobodyElse() {
		for (int k = 1; k <= 4; k++) {
			for (int m = 1; m <= 6; m++) {
				List<String> challengers = players("c", k);
				List<String> field = players("f", m);
				List<String> entrants = new ArrayList<>(field);
				entrants.addAll(1, challengers);
				List<Pairing> pairings = Schedule.pairings(entrants, Set.copyOf(challengers),
						settings(Format.GAUNTLET, 1, 2).withDefaults(PROPERTIES), new SecureRandom(), List.of());
				int rounds = Math.max(k, m);
				assertThat(pairings).as("no byes").noneMatch(Pairing::bye);
				assertThat(pairings).extracting(Pairing::round).containsOnly(rounds(2 * rounds));
				for (int round = 1; round <= 2 * rounds; round++) {
					int r = round;
					assertThat(pairings.stream().filter(pairing -> pairing.round() == r)).hasSize(Math.min(k, m));
				}
				nobodyTwiceInARound(pairings);
				for (int cycle = 0; cycle < 2; cycle++) {
					int c = cycle;
					List<Pairing> inCycle = pairings.stream()
						.filter(pairing -> (pairing.round() - 1) / rounds == c)
						.toList();
					Set<Set<String>> met = new HashSet<>();
					for (Pairing pairing : inCycle) {
						assertThat(challengers.contains(pairing.white()) != challengers.contains(pairing.black()))
							.as("a challenger against a field engine").isTrue();
						assertThat(met.add(Set.of(pairing.white(), pairing.black()))).as("once per cycle").isTrue();
					}
					assertThat(met).hasSize(k * m);
				}
			}
		}
	}

	@Test
	void theExampleOfTheSpec() {
		List<Pairing> pairings = Schedule.pairings(List.of("C1", "A", "C2", "B", "D"), Set.of("C1", "C2"),
				settings(Format.GAUNTLET, 1, 1).withDefaults(PROPERTIES), new SecureRandom(), List.of());

		assertThat(pairings).extracting(pairing -> pairing.label() + " " + pairing.white() + "-" + pairing.black())
			.containsExactly("1.1.1 C1-A", "1.2.1 C2-B", "2.1.1 B-C1", "2.2.1 D-C2", "3.1.1 C1-D", "3.2.1 C2-A");
	}

	@Test
	void coloursAlternateForOneChallengerAndEvenCyclesSwapThem() {
		List<Pairing> pairings = Schedule.pairings(List.of("C", "A", "B", "D"), Set.of("C"),
				settings(Format.GAUNTLET, 1, 2).withDefaults(PROPERTIES), new SecureRandom(), List.of());

		assertThat(pairings).extracting(pairing -> pairing.white().equals("C"))
			.containsExactly(true, false, true, false, true, false);
		Map<String, Set<String>> colours = new HashMap<>();
		for (Pairing pairing : pairings) {
			colours.computeIfAbsent(pairing.white() + pairing.black(), key -> new HashSet<>()).add("w");
		}
		for (String opponent : List.of("A", "B", "D")) {
			assertThat(colours).as("C has played %s with both colours", opponent).containsKeys("C" + opponent, opponent + "C");
		}
	}

	@Test
	void singleGamesReplayThePositionsOfTheirPairOfCyclesTwoGamesTakeNewOnes() {
		List<String> fens = IntStream.rangeClosed(1, 30).mapToObj(i -> "fen" + i).toList();
		List<String> players = List.of("a", "b", "c", "d");

		List<Pairing> single = Schedule.pairings(players, Set.of(), withFens(1, 3, fens), new SecureRandom(), List.of());
		assertThat(fensByRound(single)).containsExactly("fen1", "fen2", "fen3", "fen1", "fen2", "fen3", "fen4", "fen5",
				"fen6");

		List<Pairing> pairs = Schedule.pairings(players, Set.of(), withFens(2, 2, fens), new SecureRandom(), List.of());
		assertThat(fensByRound(pairs)).containsExactly("fen1", "fen2", "fen3", "fen4", "fen5", "fen6");

		List<Pairing> once = Schedule.pairings(players, Set.of(), withFens(1, 1, fens), new SecureRandom(), List.of());
		assertThat(fensByRound(once)).as("as in F04").containsExactly("fen1", "fen2", "fen3");
		assertThat(Schedule.positionCount(4, 0, withFens(1, 3, fens))).isEqualTo(6);
		assertThat(Schedule.positionCount(4, 0, withFens(2, 2, fens))).isEqualTo(6);
	}

	@Test
	void perEncounterNumbersTheEncountersOfEachGroupOfCycles() {
		TournamentSettings settings = new TournamentSettings("t", Format.GAUNTLET, null, null, null, null, null, null, 0,
				IntStream.rangeClosed(1, 30).mapToObj(i -> "fen" + i).toList(), null, null, null, null, null, null,
				PositionsPer.ENCOUNTER, 1, 2).withDefaults(PROPERTIES);

		List<Pairing> pairings = Schedule.pairings(List.of("C", "A", "B"), Set.of("C"), settings, new SecureRandom(),
				List.of());

		assertThat(pairings).extracting(Pairing::startFen).containsExactly("fen1", "fen2", "fen1", "fen2");
		assertThat(Schedule.positionCount(3, 1, settings)).isEqualTo(2);
	}

	// Starting

	@Test
	void theChallengersComeFromTheirSlotsAndOpenSlotsAreTheField() {
		connect("alice/pc", "bob/pc", "carol/pc", "dave/pc");
		UUID id = create(ALICE, gauntlet("Challenge", List.of(engine("alice/pc", true), user("bob", true)), 2, 2, 1));
		String bobsSlot = view(tournaments.view(id)).settings().slots().get(1).id();
		enter(id, BOB, bobsSlot, "bob/pc");
		enter(id, CAROL, Entry.OPEN, "carol/pc");
		enter(id, DAVE, Entry.OPEN, "dave/pc");

		TournamentView started = view(tournaments.start(id, ALICE, T0));

		assertThat(started.games()).hasSize(2 * 2 * 2);
		assertThat(started.roundsPerCycle()).isEqualTo(2);
		Set<String> challengers = Set.of("alice/pc/engine", "bob/pc/engine");
		assertThat(started.games()).allMatch(pairing -> challengers.contains(pairing.white()) != challengers.contains(pairing.black()));
		assertThat(started.standings().standings()).extracting(Standings.Standing::group)
			.containsExactly("challenger", "challenger", "field", "field");
		assertThat(started.standings().crosstable()).extracting(Standings.CrossRow::entrant)
			.containsExactlyInAnyOrderElementsOf(challengers);
		assertThat(started.standings().crosstable())
			.allSatisfy(row -> assertThat(row.results()).containsOnlyKeys("carol/pc/engine", "dave/pc/engine"));
		assertThat(summaries().getFirst().challengers()).containsExactly("alice/pc/engine", "bob/pc/engine");
	}

	@Test
	void theStartRefusesAGauntletWithoutChallengerOrFieldAndTooManyGames() {
		connect("alice/pc", "bob/pc", "carol/pc");
		UUID noChallenger = create(ALICE, gauntlet("No challenger", List.of(engine("alice/pc", false)), 2, 1, 1));
		enter(noChallenger, BOB, Entry.OPEN, "bob/pc");
		assertRefused(tournaments.start(noChallenger, ALICE, T0), "at least one challenger");

		UUID noField = create(ALICE, gauntlet("No field", List.of(engine("alice/pc", true)), 2, 1, 1));
		assertRefused(tournaments.start(noField, ALICE, T0), "at least 2 entries");
		UUID onlyChallengers = create(ALICE, gauntlet("Only challengers",
				List.of(engine("alice/pc", true), user("bob", true)), 1, 1, 1));
		enter(onlyChallengers, BOB, view(tournaments.view(onlyChallengers)).settings().slots().get(1).id(), "bob/pc");
		assertRefused(tournaments.start(onlyChallengers, ALICE, T0), "at least one challenger and one other engine");
		tournaments.delete(onlyChallengers, ALICE);
		tournaments.delete(noField, ALICE);
		tournaments.delete(noChallenger, ALICE);

		tournaments = new Tournaments(List.of(), new TournamentProperties(64, 100), () -> new UUID(1, ids.incrementAndGet()),
				new Effects());
		connect("alice/pc", "bob/pc", "carol/pc");
		UUID big = create(ALICE, new TournamentSettings("Big", Format.ROUND_ROBIN, null, null, null, null, null,
				List.of(engine("alice/pc", false)), 2, null, null, null, null, null, null, null, null, 2, 20));
		enter(big, BOB, Entry.OPEN, "bob/pc");
		enter(big, CAROL, Entry.OPEN, "carol/pc");
		assertRefused(tournaments.start(big, ALICE, T0), "this schedule has 120 games, at most 100");
	}

	@Test
	void roundByRoundWaitsForTheLastRoundOfACycleBeforeTheNextCycle() {
		connect("alice/pc", "bob/pc", "carol/pc");
		UUID id = create(ALICE, new TournamentSettings("Cycles", Format.ROUND_ROBIN, null, null, null, null, null,
				List.of(engine("alice/pc", false)), 2, null, RoundMode.ROUND_BY_ROUND, null, null, null, null, null, null,
				1, 2));
		enter(id, BOB, Entry.OPEN, "bob/pc");
		enter(id, CAROL, Entry.OPEN, "carol/pc");
		List<GameSetup> playing = new ArrayList<>(launched(tournaments.start(id, ALICE, T0)));
		List<Integer> order = new ArrayList<>();
		while (!playing.isEmpty()) {
			GameSetup done = playing.removeFirst();
			int round = Integer.parseInt(done.round().split("\\.")[0]);
			assertThat(view(tournaments.view(id)).games())
				.as("no lower round is open while round %d plays", round)
				.noneMatch(pairing -> pairing.round() < round && pairing.status() != Pairing.Status.PLAYED
						&& !pairing.bye());
			order.add(round);
			playing.addAll(launched(tournaments.gameEnded(
					new FinishedGame(done, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true), T0)));
		}
		assertThat(order).containsExactly(1, 2, 3, 4, 5, 6);
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	// Helpers

	private static void nobodyTwiceInARound(List<Pairing> pairings) {
		Map<Integer, Set<String>> busy = new HashMap<>();
		for (Pairing pairing : pairings) {
			if (pairing.bye() || pairing.game() != 1) {
				continue;
			}
			Set<String> round = busy.computeIfAbsent(pairing.round(), r -> new HashSet<>());
			assertThat(round.add(pairing.white()) && round.add(pairing.black())).as("round %d", pairing.round()).isTrue();
		}
	}

	private static List<String> fensByRound(List<Pairing> pairings) {
		Map<Integer, String> byRound = new java.util.TreeMap<>();
		pairings.forEach(pairing -> byRound.putIfAbsent(pairing.round(), pairing.startFen()));
		return List.copyOf(byRound.values());
	}

	private static TournamentSettings withFens(int games, int cycles, List<String> fens) {
		return new TournamentSettings("t", Format.ROUND_ROBIN, null, null, null, null, null, null, 0, fens, null, null,
				null, null, null, null, null, games, cycles).withDefaults(PROPERTIES);
	}

	private static Integer[] rounds(int count) {
		return IntStream.rangeClosed(1, count).boxed().toArray(Integer[]::new);
	}

	private static List<String> players(String prefix, int count) {
		return IntStream.rangeClosed(1, count).mapToObj(i -> prefix + i).toList();
	}

	private static TournamentSettings settings(Format format, Integer games, Integer cycles) {
		return new TournamentSettings("t", format, null, null, null, null, null, null, 0, null, null, null, null, null,
				null, null, null, games, cycles);
	}

	private static TournamentSettings gauntlet(String name, List<Slot> slots, int openSlots, int games, int cycles) {
		return ownEnginesToo(new TournamentSettings(name, Format.GAUNTLET, null, null, null, null, null, slots, openSlots,
				null, null, null, null, null, null, null, null, games, cycles));
	}

	private static String problem(TournamentSettings settings) {
		return settings.withDefaults(PROPERTIES).problem(PROPERTIES).map(Failure::field).orElse(null);
	}

	private static Slot engine(String client, boolean challenger) {
		return new Slot(null, new Slot.EngineRef(client, "engine"), null, challenger);
	}

	private static Slot user(String name, boolean challenger) {
		return new Slot(null, null, name, challenger);
	}

	private void connect(String... names) {
		tournaments.lobby(clients.connect(names).lobby(), T0);
	}

	private UUID create(Account owner, TournamentSettings settings) {
		return view(tournaments.create(ownEnginesToo(settings), owner, T0)).id();
	}

	private void enter(UUID id, Account account, String slot, String client) {
		assertThat(tournaments.enter(id, account, slot, client, "engine", T0).failure()).isNull();
	}

	@SuppressWarnings("unchecked")
	private List<TournamentSummary> summaries() {
		return (List<TournamentSummary>) tournaments.list(null, ALICE, true).reply();
	}

	private static List<GameSetup> launched(Effects effects) {
		assertThat(effects.failure()).isNull();
		return effects.launches.stream().map(Effects.Launch::setup).toList();
	}

	private static void assertRefused(Effects effects, String reason) {
		assertThat(effects.failure()).isNotNull();
		assertThat(effects.failure().status()).isEqualTo(409);
		assertThat(effects.failure().reason()).contains(reason);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}

	/** The owner's engines play in the owner's own tournaments here, as before F41. */
	private static TournamentSettings ownEnginesToo(TournamentSettings settings) {
		return settings.engineJoin() == null ? settings.withEngineJoin(EngineJoin.ALL) : settings;
	}

}
