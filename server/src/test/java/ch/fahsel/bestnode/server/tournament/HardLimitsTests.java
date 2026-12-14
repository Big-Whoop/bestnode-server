package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Footprint;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameEvent;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.MachineLoad;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Hard limits, measured footprints and reservations (F22, ADR 0035), on the state machine. */
class HardLimitsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-14T04:00:00Z");

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	/** Opponents that play one game at a time. */
	private static final Limits OTHERS = Fakes.ONE_GAME;

	/** Opponents that may play several games at once themselves, so that box finds free opponents at the start. */
	private static final Limits BIG = new Limits(64, 64_000, 100);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()),
			new Effects());

	private final Clients clients = new Clients();

	@Test
	void anEngineWithinSixThreadsPlaysSixGamesAtOnceButNeverMore() {
		connectBoxAnd(new Limits(6, 64_000, 100), engine("sf", 1), 7, BIG);
		UUID id = tournament("t", null, "box/sf");

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(launchesOf(start, "box/sf")).isEqualTo(6);
		Map<String, Integer> most = playToTheEnd(id, start);
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(most.get("box/sf")).isEqualTo(6);
	}

	@Test
	void aTournamentLimitOnlyLowersWhatTheLimitsAllow() {
		connectBoxAnd(new Limits(16, 64_000, 100), engine("sf", 1), 5, BIG);
		UUID strict = tournament("strict", 1, "box/sf");

		assertThat(playToTheEnd(strict, tournaments.start(strict, YOLO, T0)).get("box/sf")).isEqualTo(1);
	}

	@Test
	void aFourThreadEngineCountsFourThreadsAndItsMemory() {
		connectBoxAnd(new Limits(16, 64_000, 100), engine("obsidian", 4), 9, BIG);
		UUID id = tournament("t", null, "box/obsidian");

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(launchesOf(start, "box/obsidian")).isEqualTo(4);
		var memoryBound = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var small = new Clients().connect("box", new Limits(16, 1_000, 100), engine("obsidian", 4));
		for (int i = 1; i <= 9; i++) {
			small.connect("o" + i, BIG, Fakes.engine("e", "o" + i, 500, true));
		}
		memoryBound.lobby(small.lobby(), T0);
		UUID bound = view(memoryBound.create(settings("memory", null), YOLO, T0)).id();
		memoryBound.enter(bound, YOLO, null, "box", "obsidian", T0);
		for (int i = 1; i <= 9; i++) {
			memoryBound.enter(bound, YOLO, null, "o" + i, "e", T0);
		}
		assertThat(launchesOf(memoryBound.start(bound, YOLO, T0), "box/obsidian")).as("400 MB per game in 1000 MB")
			.isEqualTo(2);
	}

	@Test
	void anIdleEntryKeepsItsReservationSoThatItsNextGameStarts() {
		connectBoxAnd(new Limits(4, 64_000, 100), engine("sf", 1), 8, BIG);
		UUID first = view(tournaments.create(settings("first", null), YOLO, T0)).id();
		UUID second = view(tournaments.create(settings("second", null), YOLO, T0)).id();
		enter(first, "box", "sf");
		enter(second, "box", "sf");
		for (int i = 1; i <= 4; i++) {
			enter(first, "o" + i, "e");
			enter(second, "o" + (i + 4), "e");
		}

		Effects one = tournaments.start(first, YOLO, T0);
		Effects other = tournaments.start(second, YOLO, T0);

		assertThat(launchesOf(one, "box/sf")).isEqualTo(4);
		assertThat(launchesOf(other, "box/sf")).as("all four threads in use").isZero();
		GameSetup done = one.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> involves(setup, "box/sf"))
			.findFirst()
			.orElseThrow();
		Effects ended = tournaments.gameEnded(played(done), T0);
		// the second tournament's entry has no game, so it reserves the thread that came free: its game starts
		assertThat(ended.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().tournamentId()).isEqualTo(second));
	}

	@Test
	void anExpensiveEntryStartsItsGamesAlthoughCheapGamesWait() {
		clients.connect("box", new Limits(8, 64_000, 100), engine("sf", 1), engine("obsidian", 4));
		for (int i = 1; i <= 12; i++) {
			clients.connect("o" + i, BIG, Fakes.engine("e", "o" + i, 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		UUID id = view(tournaments.create(settings("t", null), YOLO, T0)).id();
		enter(id, "box", "sf");
		enter(id, "box", "obsidian");
		for (int i = 1; i <= 12; i++) {
			enter(id, "o" + i, "e");
		}

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(launchesOf(start, "box/obsidian")).isGreaterThanOrEqualTo(1);
		long threads = launchesOf(start, "box/sf") + 4 * launchesOf(start, "box/obsidian");
		assertThat(threads).isLessThanOrEqualTo(8);
	}

	@Test
	void enteringOrStartingBeyondTheReservationsIsRefusedNamingTheClient() {
		connectBoxAnd(new Limits(4, 64_000, 100), engine("obsidian", 4), 4, BIG);
		clients.connect("box", new Limits(4, 64_000, 100), engine("obsidian", 4), engine("sf", 1));
		tournaments.lobby(clients.lobby(), T0);
		UUID running = view(tournaments.create(settings("running", null), YOLO, T0)).id();
		UUID later = view(tournaments.create(settings("later", null), YOLO, T0)).id();
		UUID open = view(tournaments.create(settings("open", null), YOLO, T0)).id();
		enter(running, "box", "obsidian");
		enter(running, "o1", "e");
		enter(later, "box", "obsidian");
		enter(later, "o2", "e");
		assertThat(enter(running, "box", "sf").failure().reason()).as("two entries of box in one tournament")
			.contains("box cannot carry one more game per entry");
		tournaments.start(running, YOLO, T0);

		Effects refusedStart = tournaments.start(later, YOLO, T0);
		Effects refusedEntry = enter(open, "box", "sf");

		assertThat(refusedStart.failure().status()).isEqualTo(409);
		assertThat(refusedStart.failure().reason()).startsWith("box cannot carry one more game per entry: its entries "
				+ "need 8 threads and 800 MB, its limits are 4 threads and 64000 MB");
		assertThat(refusedEntry.failure().reason()).contains("box cannot carry one more game per entry");
	}

	@Test
	void lowerLimitsAfterAReconnectWithdrawTheEntryOfTheTournamentThatStartedLast() {
		clients.connect("box", new Limits(8, 64_000, 100), engine("a", 4), engine("b", 4));
		clients.connect("o1", BIG, Fakes.engine("e", "o1", 500, true));
		clients.connect("o2", BIG, Fakes.engine("e", "o2", 500, true));
		tournaments.lobby(clients.lobby(), T0);
		UUID first = view(tournaments.create(settings("first", null), YOLO, T0)).id();
		UUID second = view(tournaments.create(settings("second", null), YOLO, T0)).id();
		enter(first, "box", "a");
		enter(first, "o1", "e");
		enter(second, "box", "b");
		enter(second, "o2", "e");
		List<GameSetup> games = new ArrayList<>(tournaments.start(first, YOLO, T0).launches.stream()
			.map(Effects.Launch::setup)
			.toList());
		games.addAll(tournaments.start(second, YOLO, T0.plusSeconds(1)).launches.stream().map(Effects.Launch::setup).toList());
		assertThat(games).hasSize(2);

		// four threads now: each entry reserving one game of four threads would wait for the other forever
		clients.connect("box", new Limits(4, 64_000, 100), engine("a", 4), engine("b", 4));
		tournaments.lobby(clients.lobby(), T0.plusSeconds(3));

		assertThat(view(tournaments.view(second)).entries()).filteredOn(entry -> entry.id().equals("box/b"))
			.singleElement()
			.satisfies(entry -> {
				assertThat(entry.status()).isEqualTo("withdrawn");
				assertThat(entry.withdrawnReason()).contains("box cannot carry one more game per entry");
			});
		assertThat(view(tournaments.view(first)).entries()).filteredOn(entry -> entry.id().equals("box/a"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.status()).isEqualTo("active"));
	}

	@Test
	void entriesShowHowManyGamesFitTheirClientAndTheTournament() {
		clients.connect("big", new Limits(16, 64_000, 100), engine("sf", 1))
			.connect("small", new Limits(2, 64_000, 100), engine("sf", 1))
			.connect("memory", new Limits(16, 250, 100), engine("sf", 1))
			.connect("four", new Limits(16, 64_000, 100), engine("sf", 4));
		tournaments.lobby(clients.lobby(), T0);
		UUID free = view(tournaments.create(settings("free", null), YOLO, T0)).id();
		UUID capped = view(tournaments.create(settings("capped", 3), YOLO, T0)).id();
		for (String client : List.of("big", "small", "memory", "four")) {
			enter(free, client, "sf");
			enter(capped, client, "sf");
		}

		assertThat(view(tournaments.view(free)).settings().maxParallel()).isEqualTo(TournamentSettings.NO_LIMIT);
		assertThat(view(tournaments.view(free)).entries()).extracting(EntryView::id, EntryView::maxParallel)
			.containsExactly(tuple("big/sf", 16), tuple("small/sf", 2), tuple("memory/sf", 2), tuple("four/sf", 4));
		assertThat(view(tournaments.view(capped)).entries()).extracting(EntryView::id, EntryView::maxParallel)
			.containsExactly(tuple("big/sf", 3), tuple("small/sf", 2), tuple("memory/sf", 2), tuple("four/sf", 3));
	}

	@Test
	void storedAutoReadsAsNoLimitAndSettingsFromBeforeParallelGamesPlayOneAtATime() {
		TournamentSettings stored = settings("old", null);
		assertThat(stored.maxParallelCap()).isEqualTo(1);
		assertThat(stored.withDefaults(PROPERTIES).maxParallel()).isEqualTo(TournamentSettings.NO_LIMIT);
		assertThat(stored.withDefaults(PROPERTIES).maxParallelCap()).isEqualTo(Integer.MAX_VALUE);
		assertThat(settings("six", 6).maxParallelCap()).isEqualTo(6);
		assertThat(settings("x", 65).withDefaults(PROPERTIES).problem(PROPERTIES)).hasValueSatisfying(
				failure -> assertThat(failure.field()).isEqualTo("maxParallel"));
	}

	@Test
	void anAutoJoinedEntryStaysWithinTheShareAndAHandEntryUsesTheRest() {
		// 16 threads, a quarter of them for auto-join: one game of the four-thread engine
		clients.connect("bob/pc", new Limits(16, 64_000, 25), auto("obsidian", 4));
		for (int i = 1; i <= 6; i++) {
			clients.connect("o" + i + "/pc", BIG, Fakes.engine("e", "o" + i, 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
		UUID id = view(tournaments.create(autoSettings("auto", 1), YOLO, T0)).id();
		for (int i = 1; i <= 6; i++) {
			enter(id, "o" + i + "/pc", "e");
		}

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(view(start).entries()).filteredOn(EntryView::auto).extracting(EntryView::id)
			.containsExactly("bob/pc/obsidian");
		assertThat(launchesOf(start, "bob/pc/obsidian")).as("4 of 4 auto-joined threads").isEqualTo(1);
		assertThat(view(start).entries()).filteredOn(EntryView::auto).singleElement()
			.satisfies(entry -> assertThat(entry.maxParallel()).isEqualTo(1));
		UUID next = view(tournaments.create(autoSettings("next", 1), YOLO, T0)).id();
		assertThat(view(tournaments.view(next)).autoJoinCandidates()).as("its share is reserved").isEmpty();
	}

	@Test
	void theMachineLoadCountsTheGamesOfEachSidesClientAndKeepsItsPeak() {
		connectBoxAnd(new Limits(3, 64_000, 100), engine("sf", 1), 3, BIG);
		UUID id = tournament("t", null, "box/sf");

		Effects start = tournaments.start(id, YOLO, T0);

		List<GameSetup> boxGames = start.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> involves(setup, "box/sf"))
			.toList();
		int held = boxGames.size();
		assertThat(held).isGreaterThan(1);
		GameSetup first = boxGames.getFirst();
		boolean boxWhite = first.white().client().equals("box");
		assertThat(start.loads).filteredOn(load -> load.gameId().equals(first.id()))
			.singleElement()
			.satisfies(load -> {
				assertThat(boxWhite ? load.now().white() : load.now().black()).isEqualTo(held);
				String opponent = boxWhite ? first.black().client() : first.white().client();
				long theirs = start.launches.stream()
					.filter(launch -> launch.setup().white().client().equals(opponent)
							|| launch.setup().black().client().equals(opponent))
					.count();
				assertThat(boxWhite ? load.now().black() : load.now().white()).isEqualTo((int) theirs);
			});

		Effects ended = tournaments.gameEnded(played(boxGames.get(1)), T0);

		GameEvent.LoadChanged after = ended.loads.stream()
			.filter(load -> load.gameId().equals(first.id()))
			.reduce((one, other) -> other)
			.orElseThrow();
		assertThat(boxWhite ? after.now().white() : after.now().black()).isLessThan(held);
		assertThat(boxWhite ? after.peak().white() : after.peak().black()).isEqualTo(held);
		Effects firstEnded = tournaments.gameEnded(played(first), T0);
		assertThat(firstEnded.writes).filteredOn(Effects.SaveGame.class::isInstance)
			.singleElement()
			.satisfies(write -> {
				MachineLoad load = ((Effects.SaveGame) write).load();
				assertThat(boxWhite ? load.white() : load.black()).isEqualTo(held);
			});
	}

	@Test
	void aReplacementGameKeepsThePeakOfTheGameItContinues() {
		connectBoxAnd(new Limits(3, 64_000, 100), engine("sf", 1), 3, BIG);
		UUID id = tournament("t", null, "box/sf");
		List<GameSetup> boxGames = tournaments.start(id, YOLO, T0)
			.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> involves(setup, "box/sf"))
			.toList();
		int held = boxGames.size();
		assertThat(held).isGreaterThan(1);
		GameSetup first = boxGames.getFirst();
		boolean boxWhite = first.white().client().equals("box");
		for (GameSetup other : boxGames.subList(1, held)) {
			tournaments.gameEnded(played(other), T0);
		}

		Effects interrupted = tournaments.gameEnded(new FinishedGame(first, null, Termination.ABORTED,
				"the server restarted", List.of(new PlayedMove("e2e4", "e4", 59_000, 1_000, 0, null)), T0, T0, true,
				new Interruption(AFTER_E4, 59_000, 60_000, null)), T0);
		GameSetup replacement = interrupted.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> setup.continues() != null)
			.findFirst()
			.orElseThrow();
		Effects ended = tournaments.gameEnded(played(replacement), T0);

		assertThat(ended.writes).filteredOn(Effects.SaveGame.class::isInstance)
			.singleElement()
			.satisfies(write -> {
				MachineLoad load = ((Effects.SaveGame) write).load();
				assertThat(boxWhite ? load.white() : load.black()).isEqualTo(held);
			});
	}

	@Test
	void anEngineThatIsAwayStartsItsGamesOneAtATime() {
		connectBoxAnd(new Limits(16, 64_000, 100), engine("sf", 1), 5, BIG);
		UUID id = tournament("t", null, "box/sf");
		clients.disconnect("box");
		tournaments.lobby(clients.lobby(), T0);

		Effects start = tournaments.start(id, YOLO, T0);

		List<GameSetup> away = start.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> involves(setup, "box/sf"))
			.toList();
		assertThat(away).hasSize(1);
		Effects next = tournaments.gameEnded(played(away.getFirst()), T0);
		assertThat(next.launches).filteredOn(launch -> involves(launch.setup(), "box/sf")).hasSize(1);
	}

	private void connectBoxAnd(Limits limits, EngineDescription engine, int others, Limits theirs) {
		clients.connect("box", limits, engine);
		for (int i = 1; i <= others; i++) {
			clients.connect("o" + i, theirs, Fakes.engine("e", "o" + i, 500, true));
		}
		tournaments.lobby(clients.lobby(), T0);
	}

	/** A tournament with available opponents, {@code first} entered first, then every other connected client. */
	private UUID tournament(String name, Integer maxParallel, String first) {
		UUID id = view(tournaments.create(settings(name, maxParallel), YOLO, T0)).id();
		String[] parts = first.split("/");
		assertThat(enter(id, parts[0], parts[1]).failure()).isNull();
		for (int i = 1; tournamentsHasClient("o" + i); i++) {
			assertThat(enter(id, "o" + i, "e").failure()).isNull();
		}
		return id;
	}

	private boolean tournamentsHasClient(String client) {
		return clients.lobby().connected(client);
	}

	/** Plays every game as it starts, white winning; returns the most games each entrant held at once. */
	private Map<String, Integer> playToTheEnd(UUID id, Effects start) {
		Map<String, Integer> most = new HashMap<>();
		List<GameSetup> playing = new ArrayList<>(start.launches.stream().map(Effects.Launch::setup).toList());
		while (!playing.isEmpty()) {
			Map<String, Integer> now = new HashMap<>();
			for (GameSetup game : playing) {
				now.merge(entrant(game.white()), 1, Integer::sum);
				now.merge(entrant(game.black()), 1, Integer::sum);
			}
			now.forEach((entrant, games) -> most.merge(entrant, games, Math::max));
			GameSetup done = playing.removeFirst();
			tournaments.gameEnded(played(done), T0).launches.forEach(launch -> playing.add(launch.setup()));
		}
		assertThat(view(tournaments.view(id)).games()).noneMatch(pairing -> pairing.status() == Pairing.Status.PENDING);
		return most;
	}

	private static String entrant(ch.fahsel.bestnode.server.game.Player player) {
		return player.client() + "/" + player.engine().name();
	}

	private static boolean involves(GameSetup setup, String entrant) {
		return entrant(setup.white()).equals(entrant) || entrant(setup.black()).equals(entrant);
	}

	/** An engine whose one game uses {@code threads} threads and 100 MB per thread. */
	private static EngineDescription engine(String name, int threads) {
		return Fakes.engine(name, name + " 1", 500, true).withFootprint(new Footprint(threads, threads * 100L));
	}

	private static EngineDescription auto(String name, int threads) {
		EngineDescription plain = engine(name, threads);
		return new EngineDescription(plain.name(), plain.idName(), plain.idAuthor(), plain.options(), null, null,
				new AutoJoin(null, null, null, null, null, null, null, null), null, plain.footprint());
	}

	private static long launchesOf(Effects effects, String entrant) {
		return effects.launches.stream().filter(launch -> involves(launch.setup(), entrant)).count();
	}

	private Effects enter(UUID id, String client, String engine) {
		return tournaments.enter(id, YOLO, null, client, engine, T0);
	}

	private static TournamentSettings settings(String name, Integer maxParallel) {
		return new TournamentSettings(name, null, null, null, null, false, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, maxParallel);
	}

	/** Settings with auto-join on and {@code free} open slots beyond those of the entries made by hand. */
	private static TournamentSettings autoSettings(String name, int free) {
		return new TournamentSettings(name, null, null, null, null, false, null, null, 6 + free, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, null, null, true);
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
