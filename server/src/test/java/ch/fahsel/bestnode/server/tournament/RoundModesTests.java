package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.AwayPlayer;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Round by round and available opponents (F11), on the state machine. */
class RoundModesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private static final Limits DEFAULTS = Fakes.limits(2, 1);

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	private Effects lastStart;

	@Test
	void aNewTournamentPlaysRoundByRoundAndOldSettingsWithAvailableOpponents() {
		assertThat(settings("new", null).withDefaults(PROPERTIES).roundMode()).isEqualTo(RoundMode.ROUND_BY_ROUND);
		assertThat(settings("new", RoundMode.AVAILABLE_OPPONENTS).withDefaults(PROPERTIES).roundMode())
			.isEqualTo(RoundMode.AVAILABLE_OPPONENTS);
		var stored = new TournamentSettings("old", Format.ROUND_ROBIN, 60_000L, 1_000L, 1, false, null, null, 64, List.of(), null);
		assertThat(stored.roundByRound()).as("stored before F11").isFalse();
	}

	@Test
	void theModeCanBeChangedOnlyBeforeTheStart() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		UUID id = view(tournaments.create(settings("t", null), YOLO, T0)).id();

		assertThat(view(tournaments.update(id, settings("t", RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).settings()
			.roundMode()).isEqualTo(RoundMode.AVAILABLE_OPPONENTS);
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);
		tournaments.start(id, YOLO, T0);
		assertThat(tournaments.update(id, settings("t", RoundMode.ROUND_BY_ROUND), YOLO, T0).failure().status())
			.isEqualTo(409);
	}

	@Test
	void ratedChangesOnlyWhenAnEditSaysSoAndOnlyBeforeTheStart() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		UUID id = view(tournaments.create(settings("r", null), YOLO, T0)).id();
		var unrated = new TournamentSettings("r", Format.ROUND_ROBIN, null, null, null, null, null, null, 64, null, null,
				null, null, null, null, null, null, null, null, null, false);

		assertThat(view(tournaments.update(id, unrated, YOLO, T0)).settings().rated()).isFalse();
		assertThat(view(tournaments.update(id, settings("r", null), YOLO, T0)).settings().rated())
			.as("an edit without a word on it keeps it")
			.isFalse();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);
		tournaments.start(id, YOLO, T0);
		assertThat(tournaments.update(id, settings("r", null), YOLO, T0).failure().status()).isEqualTo(409);
	}

	@Test
	void roundByRoundStartsTheNextRoundWhenEveryGameOfTheRoundHasEnded() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, "a", "b", "c", "d");
		assertThat(lastStart.launches).hasSize(2).allMatch(launch -> launch.setup().round().startsWith("1."));
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();

		assertThat(tournaments.gameEnded(played(first), T0).launches).as("round 1 still runs").isEmpty();
		Effects ended = tournaments.gameEnded(played(second), T0);

		assertThat(ended.launches).hasSize(2).allMatch(launch -> launch.setup().round().startsWith("2."));
		assertThat(view(tournaments.view(id)).games()).filteredOn(pairing -> pairing.round() == 3)
			.allMatch(pairing -> pairing.status() == Pairing.Status.PENDING);
	}

	@Test
	void roundByRoundPlaysAGameThatDidNotCountAgainBeforeTheNextRound() {
		// two threads each: one game per entry fits in two running tournaments (F22)
		for (String client : List.of("a", "b", "c", "d")) {
			clients.connect(client, Fakes.limits(2, 2), Fakes.engine(client + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		started(RoundMode.ROUND_BY_ROUND, "a", "b", "c", "d");
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();
		tournaments.gameEnded(played(first), T0);

		Effects again = tournaments.gameEnded(notCounted(second), T0);

		assertThat(again.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().round()).isEqualTo(second.round()));
		assertThat(tournaments.gameEnded(played(again.launches.getFirst().setup()), T0).launches).hasSize(2)
			.allMatch(launch -> launch.setup().round().startsWith("2."));
	}

	@Test
	void roundByRoundStartsAReleasedGameWithoutItsAbsentEngineAndGoesOn() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, "a", "b", "c", "d");
		tournaments.gameEnded(played(lastStart.launches.get(0).setup()), T0);
		Effects round2 = tournaments.gameEnded(played(lastStart.launches.get(1).setup()), T0);
		GameSetup ofA = round2.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> isA(setup.white()) || isA(setup.black()))
			.findFirst()
			.orElseThrow();
		GameSetup other = round2.launches.stream().map(Effects.Launch::setup).filter(setup -> setup != ofA).findFirst()
			.orElseThrow();
		// a leaves during round 2; its game did not count, and starts again at once, without a (F12).
		tournaments.lobby(clients.disconnect("a").lobby(), T0.plusSeconds(1));
		Effects again = tournaments.gameEnded(notCounted(ofA), T0.plusSeconds(2));

		assertThat(again.launches).singleElement().satisfies(launch -> {
			GameSetup setup = launch.setup();
			assertThat(setup.round()).isEqualTo(ofA.round());
			assertThat(isA(setup.white()) ? setup.white() : setup.black()).isInstanceOf(AwayPlayer.class);
		});
		assertThat(tournaments.gameEnded(played(other), T0.plusSeconds(3)).launches).as("round 2 is not done").isEmpty();

		// a loses on time; round 3 starts, a's game again without it.
		Effects round3 = tournaments.gameEnded(played(again.launches.getFirst().setup()), T0.plusSeconds(60));

		assertThat(round3.launches).hasSize(2).allMatch(launch -> launch.setup().round().startsWith("3."));
		assertThat(round3.launches).filteredOn(launch -> isA(launch.setup().white()) || isA(launch.setup().black()))
			.singleElement();
		assertThat(view(tournaments.view(id)).entries()).allMatch(entry -> entry.status().equals("active"));
	}

	@Test
	void availableOpponentsStartsAnAbsentEnginesGameOnlyWhenThePresentOneHasNothingElseLeft() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.AVAILABLE_OPPONENTS, "a", "b", "c", "d");
		tournaments.lobby(clients.disconnect("a").lobby(), T0);
		List<GameSetup> running = new ArrayList<>(lastStart.launches.stream().map(Effects.Launch::setup).toList());
		List<GameSetup> withoutA = new ArrayList<>();
		// Play on until the tournament is over: every game but a's has two present engines.
		for (int step = 0; step < 20 && !running.isEmpty(); step++) {
			GameSetup done = running.removeFirst();
			for (Effects.Launch launch : tournaments.gameEnded(played(done), T0.plusSeconds(step)).launches) {
				GameSetup setup = launch.setup();
				running.add(setup);
				if (isA(setup.white()) || isA(setup.black())) {
					Player present = isA(setup.white()) ? setup.black() : setup.white();
					String entrant = present.client() + "/engine";
					assertThat(isA(setup.white()) ? setup.white() : setup.black()).isInstanceOf(AwayPlayer.class);
					assertThat(view(tournaments.view(id)).games())
						.as("%s has nothing left with a present opponent", entrant)
						.filteredOn(pairing -> pairing.involves(entrant) && !pairing.involves("a/engine"))
						.noneMatch(pairing -> pairing.status() == Pairing.Status.PENDING);
					withoutA.add(setup);
				}
			}
		}

		assertThat(withoutA).isNotEmpty();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	private static boolean isA(Player player) {
		return player.client().equals("a");
	}

	@Test
	void roundByRoundNeverStartsALaterRoundWhileLimitsHoldUpTheReleasedOne() {
		tournaments.lobby(clients.connect("box", Fakes.limits(2, 2), engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1))
			.connect("z", DEFAULTS, engines("z", 1))
			.connect("w", DEFAULTS, engines("w", 1))
			.lobby(), T0);
		UUID id = view(tournaments.create(settings("t", RoundMode.ROUND_BY_ROUND), YOLO, T0)).id();
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "z/e1", "w/e1")) {
			String[] parts = entrant.split("/");
			assertThat(tournaments.enter(id, YOLO, null, parts[0], parts[1], T0).failure()).isNull();
		}

		boolean[] ahead = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(ahead[0]).as("a game of a later round started").isFalse();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void availableOpponentsStartsGamesOfLaterRoundsAsBefore() {
		tournaments.lobby(clients.connect("box", Fakes.limits(2, 2), engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1))
			.connect("z", DEFAULTS, engines("z", 1))
			.connect("w", DEFAULTS, engines("w", 1))
			.lobby(), T0);
		UUID id = view(tournaments.create(settings("t", RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "z/e1", "w/e1")) {
			String[] parts = entrant.split("/");
			tournaments.enter(id, YOLO, null, parts[0], parts[1], T0);
		}

		boolean[] ahead = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(ahead[0]).isTrue();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void availableOpponentsAlwaysStartsTheEarliestGameWhoseEnginesAreFree() {
		tournaments.lobby(clients.connect("a", "b", "c", "d", "e", "f").lobby(), T0);
		var twoCycles = new TournamentSettings("t", Format.ROUND_ROBIN, null, null, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, 1, 2);
		UUID id = view(tournaments.create(twoCycles, YOLO, T0)).id();
		for (String client : List.of("a", "b", "c", "d", "e", "f")) {
			tournaments.enter(id, YOLO, null, client, "engine", T0);
		}
		List<GameSetup> running = new ArrayList<>();
		Effects effects = tournaments.start(id, YOLO, T0);
		int launches = 0;
		// Games end in a scrambled order, as with engines of different speeds.
		for (int step = 0; step < 100; step++) {
			assertEarliestFirst(id, effects);
			effects.launches.forEach(launch -> running.add(launch.setup()));
			launches += effects.launches.size();
			if (running.isEmpty()) {
				break;
			}
			GameSetup done = running.remove((step * 7 + 3) % running.size());
			effects = tournaments.gameEnded(played(done), T0.plusSeconds(step));
		}

		assertThat(launches).isEqualTo(30);
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	/**
	 * Asserts that every pending game before a game just started, in playing order, waits for an engine that plays a
	 * game that ran before or started ahead of it: no later game took an engine the earlier one could have had. Holds
	 * for one tournament without replacement games or away engines, whose engines play one game at a time.
	 */
	private void assertEarliestFirst(UUID id, Effects effects) {
		List<Pairing> games = view(tournaments.view(id)).games();
		Set<UUID> launched = new HashSet<>();
		effects.launches.forEach(launch -> launched.add(launch.setup().id()));
		for (Effects.Launch launch : effects.launches) {
			Pairing started = games.stream().filter(pairing -> launch.setup().id().equals(pairing.gameId())).findFirst()
				.orElseThrow();
			games.stream()
				.filter(pairing -> pairing.status() == Pairing.Status.PENDING
						&& Tournament.PLAYING_ORDER.compare(pairing, started) < 0)
				.forEach(earlier -> assertThat(games).as("%s waits for an engine, yet %s started", earlier.label(),
						started.label())
					.anyMatch(other -> other.status() == Pairing.Status.PLAYING
							&& (other.involves(earlier.white()) || other.involves(earlier.black()))
							&& (!launched.contains(other.gameId()) || Tournament.PLAYING_ORDER.compare(other, earlier) < 0)));
		}
	}

	@Test
	void availableOpponentsKeepsPlayingWhileTwoEnginesThatMeetAreAwayAndPlaysTheirGameLast() {
		tournaments.lobby(clients.connect("a", "b", "c", "d", "e", "f").lobby(), T0);
		UUID id = started(RoundMode.AVAILABLE_OPPONENTS, "a", "b", "c", "d", "e", "f");
		tournaments.lobby(clients.disconnect("a").disconnect("b").lobby(), T0);
		List<GameSetup> running = new ArrayList<>(lastStart.launches.stream().map(Effects.Launch::setup).toList());
		List<GameSetup> bothAway = new ArrayList<>();
		for (int step = 0; step < 100 && !running.isEmpty(); step++) {
			GameSetup done = running.removeFirst();
			for (Effects.Launch launch : tournaments.gameEnded(played(done), T0.plusSeconds(step)).launches) {
				GameSetup setup = launch.setup();
				running.add(setup);
				if (setup.white() instanceof AwayPlayer && setup.black() instanceof AwayPlayer) {
					// a's and b's game against each other holds nobody back: it starts once nothing else is open
					assertThat(view(tournaments.view(id)).games())
						.filteredOn(pairing -> pairing.status() == Pairing.Status.PENDING).isEmpty();
					bothAway.add(setup);
				}
			}
		}

		// both are away, so only the clocks decide it, and the tournament ends (F12)
		assertThat(bothAway).singleElement();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void roundByRoundStartsAReleasedGameWhoseEnginesAreBothAwayAndGoesOn() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, "a", "b", "c", "d");
		tournaments.lobby(clients.disconnect("a").disconnect("b").lobby(), T0);
		List<GameSetup> running = new ArrayList<>(lastStart.launches.stream().map(Effects.Launch::setup).toList());
		List<GameSetup> bothAway = new ArrayList<>();
		for (int step = 0; step < 20 && !running.isEmpty(); step++) {
			GameSetup done = running.removeFirst();
			for (Effects.Launch launch : tournaments.gameEnded(played(done), T0.plusSeconds(step)).launches) {
				running.add(launch.setup());
				if (launch.setup().white() instanceof AwayPlayer && launch.setup().black() instanceof AwayPlayer) {
					bothAway.add(launch.setup());
				}
			}
		}

		// before F12's fix the round of a against b waited for one of them for good
		assertThat(bothAway).isNotEmpty();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void availableOpponentsKeepsRoomForAGameBetweenTwoClientsThatIsDue() {
		// Two machines with a thread to spare each: without holding room, every freed thread would go to a later
		// game within the machine, and the games between the machines would fall behind round after round.
		// Without the look-ahead of ADR 0044 the games within a machine ran 27 rounds ahead here.
		assertThat(roundsAhead(3, 4, 3, 4, 1, 6)).as("rounds a started game was ahead of the lowest pending one")
			.isLessThanOrEqualTo(2);
	}

	@Test
	void availableOpponentsStaysWithinTwoRoundsAlsoWhenAnIdleEngineCouldPlayFarAhead() {
		// As on the dev server: 9 engines on 12 threads and 8 on 8, two games per encounter. An idle engine's kept
		// room must not pay for a game far ahead while earlier games wait for room. Without the look-ahead of ADR 0044
		// games within a machine ran 33 rounds ahead here.
		assertThat(roundsAhead(9, 12, 8, 8, 2, 2)).as("rounds a started game was ahead of the lowest pending one")
			.isLessThanOrEqualTo(2);
	}

	@Test
	void availableOpponentsLetsAnEngineWithRoomOfItsOwnPlayOnlyAsFarAheadAsItsShare() {
		// x has room for 4 games per engine, y for 1: x's engines may play games of 4 rounds at once, starting at most
		// at the look-ahead's last round (ADR 0044)
		assertThat(roundsAhead(3, 12, 3, 3, 1, 10)).isLessThanOrEqualTo(2 + 3);
	}

	@Test
	void availableOpponentsLetsEnginesWithAShareOfTwoPlayOneRoundFurther() {
		assertThat(roundsAhead(4, 8, 4, 8, 2, 4)).isLessThanOrEqualTo(2 + 1);
	}

	/**
	 * Plays a round robin of the engines of two machines x and y to the end, games ending in a scrambled order, and
	 * returns how many rounds a started game was ever ahead of the lowest round with a pending game.
	 */
	private int roundsAhead(int xEngines, int xThreads, int yEngines, int yThreads, int games, int cycles) {
		tournaments.lobby(clients.connect("x", Fakes.limits(xThreads, xThreads), engines("x", xEngines))
			.connect("y", Fakes.limits(yThreads, yThreads), engines("y", yEngines))
			.lobby(), T0);
		var settings = new TournamentSettings("t", Format.ROUND_ROBIN, null, null, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, games, cycles);
		UUID id = view(tournaments.create(settings, YOLO, T0)).id();
		for (int i = 1; i <= Math.max(xEngines, yEngines); i++) {
			if (i <= xEngines) {
				assertThat(tournaments.enter(id, YOLO, null, "x", "e" + i, T0).failure()).isNull();
			}
			if (i <= yEngines) {
				assertThat(tournaments.enter(id, YOLO, null, "y", "e" + i, T0).failure()).isNull();
			}
		}
		List<GameSetup> running = new ArrayList<>();
		Effects effects = tournaments.start(id, YOLO, T0);
		int ahead = 0;
		for (int step = 0; step < 10_000; step++) {
			List<Pairing> pairings = view(tournaments.view(id)).games();
			Set<UUID> launched = new HashSet<>();
			effects.launches.forEach(launch -> launched.add(launch.setup().id()));
			int lowest = pairings.stream()
				.filter(pairing -> pairing.status() == Pairing.Status.PENDING
						|| pairing.status() == Pairing.Status.PLAYING && launched.contains(pairing.gameId()))
				.mapToInt(Pairing::round)
				.min()
				.orElse(Integer.MAX_VALUE);
			for (Effects.Launch launch : effects.launches) {
				running.add(launch.setup());
				ahead = Math.max(ahead, Integer.parseInt(launch.setup().round().split("\\.")[0]) - lowest);
			}
			if (running.isEmpty()) {
				break;
			}
			GameSetup done = running.remove((step * 7 + 3) % running.size());
			effects = tournaments.gameEnded(played(done), T0.plusSeconds(step));
		}
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
		return ahead;
	}

	@Test
	void roundByRoundContinuesAfterARestartWithTheRoundItWasIn() {
		var entries = new ArrayList<Entry>();
		for (String client : List.of("a", "b", "c", "d")) {
			entries.add(new Entry(client, "engine", client + " 1.0", entries.size() + 1, Entry.Status.ACTIVE, null, null, T0, null));
		}
		TournamentSettings settings = settings("t", RoundMode.ROUND_BY_ROUND).withDefaults(PROPERTIES);
		List<Pairing> pairings = new ArrayList<>();
		for (Pairing pairing : Berger.pairings(entries.stream().map(Entry::id).toList(), settings)) {
			pairings.add(switch (pairing.round()) {
				case 1 -> pairing.with(Pairing.Status.PLAYED, Outcome.WHITE_WINS, "normal", UUID.randomUUID());
				case 2 -> pairing.board() == 1 ? pairing.with(Pairing.Status.PLAYED, Outcome.WHITE_WINS, "normal", UUID.randomUUID())
						: pairing.with(Pairing.Status.PLAYING, null, null, UUID.randomUUID());
				default -> pairing;
			});
		}
		UUID id = UUID.randomUUID();
		var stored = new Tournament(id, settings, TournamentStatus.RUNNING, T0, T0, null, entries, pairings);
		var restarted = new Tournaments(List.of(stored), PROPERTIES, UUID::randomUUID, new Effects());

		Effects connected = restarted.lobby(new Clients().connect("a", "b", "c", "d").lobby(), T0);

		assertThat(connected.launches).as("the game of round 2 again, nothing of round 3").singleElement()
			.satisfies(launch -> assertThat(launch.setup().round()).isEqualTo("2.2.1"));
	}

	@Test
	void anEngineWaitingForTheNextRoundPlaysInAnotherTournament() {
		// two threads each: one game per entry fits in two running tournaments (F22)
		for (String client : List.of("a", "b", "c", "d")) {
			clients.connect(client, Fakes.limits(2, 2), Fakes.engine(client + " 1.0", 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		started(RoundMode.ROUND_BY_ROUND, "a", "b", "c", "d");
		Effects firstStart = lastStart;
		GameSetup ad = firstStart.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> setup.white().client().equals("a") || setup.black().client().equals("a"))
			.findFirst()
			.orElseThrow();
		UUID other = view(tournaments.create(settings("other", RoundMode.AVAILABLE_OPPONENTS), YOLO, T0)).id();
		String partner = ad.white().client().equals("a") ? ad.black().client() : ad.white().client();
		tournaments.enter(other, YOLO, null, "a", "engine", T0);
		tournaments.enter(other, YOLO, null, partner, "engine", T0);

		Effects otherStart = tournaments.start(other, YOLO, T0);

		// next to its game in the first, each engine has a thread left for the other tournament
		assertThat(otherStart.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().event()).isEqualTo("other"));
	}

	/**
	 * Plays every game as it starts, white winning; returns whether a game ever started while a lower round still had
	 * a game that was not done.
	 */
	private boolean[] playToTheEnd(UUID id, Effects start) {
		boolean[] ahead = { false };
		List<GameSetup> playing = new ArrayList<>();
		java.util.function.Consumer<Effects> launched = effects -> effects.launches.forEach(launch -> {
			int round = Integer.parseInt(launch.setup().round().split("\\.")[0]);
			boolean lowerOpen = view(tournaments.view(id)).games()
				.stream()
				.anyMatch(pairing -> pairing.round() < round && (pairing.status() == Pairing.Status.PENDING
						|| pairing.status() == Pairing.Status.PLAYING && !pairing.gameId().equals(launch.setup().id())));
			ahead[0] |= lowerOpen;
			playing.add(launch.setup());
		});
		launched.accept(start);
		while (!playing.isEmpty()) {
			GameSetup done = playing.removeFirst();
			launched.accept(tournaments.gameEnded(played(done), T0));
		}
		return ahead;
	}

	private GameSetup setupOf(UUID id, Pairing pairing) {
		// Only the id and the tournament matter to gameEnded.
		GameSetup any = lastStart.launches.getFirst().setup();
		return new GameSetup(pairing.gameId(), id, any.event(), pairing.label(), any.white(), any.black(),
				pairing.startFen(), any.timeControl(), any.multiPv(), any.ponder());
	}

	private UUID started(RoundMode mode, String... clients) {
		UUID id = view(tournaments.create(settings("t", mode), YOLO, T0)).id();
		for (String client : clients) {
			assertThat(tournaments.enter(id, YOLO, null, client, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, YOLO, T0);
		assertThat(lastStart.failure()).isNull();
		return id;
	}

	private Pairing pairing(UUID id, String label) {
		return view(tournaments.view(id)).games()
			.stream()
			.filter(pairing -> pairing.label().equals(label))
			.findFirst()
			.orElseThrow();
	}

	private static TournamentSettings settings(String name, RoundMode mode) {
		return new TournamentSettings(name, Format.ROUND_ROBIN, null, null, null, null, null, null, 64, null, mode);
	}

	private static EngineDescription[] engines(String client, int count) {
		var engines = new EngineDescription[count];
		for (int i = 0; i < count; i++) {
			engines[i] = Fakes.engine("e" + (i + 1), client + " e" + (i + 1), 500, true);
		}
		return engines;
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	/** A game that ended without counting, e.g. an engine failed before its first move. */
	private static FinishedGame notCounted(GameSetup setup) {
		return new FinishedGame(setup, null, Termination.ABORTED, "gone", List.of(), T0, T0, true);
	}

	/** The game interrupted after 1. e4 by the client of {@code by}. */
	private static FinishedGame interrupted(GameSetup setup, Color by) {
		return new FinishedGame(setup, null, Termination.ABORTED, "gone",
				List.of(new PlayedMove("e2e4", "e4", 59_000, 1_000, 0, null)), T0, T0, true,
				new Interruption(AFTER_E4, 59_000, 60_000, by));
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
