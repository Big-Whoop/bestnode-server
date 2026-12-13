package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.EngineDescription;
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

/** Several games of one engine at once (F20, ADR 0032), on the state machine. */
class ParallelGamesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64);

	private static final Instant T0 = Instant.parse("2026-12-13T22:00:00Z");

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	private static final Limits OTHERS = new Limits(2, 1);

	/** Opponents that may play several games at once themselves, so that box finds free opponents at the start. */
	private static final Limits BIG = new Limits(8, 8, 16);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()),
			new Effects());

	private final Clients clients = new Clients();

	@Test
	void anEngineAllowedSixGamesPlaysSeveralAtOnceButNeverMoreThanSix() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 6), 7);
		UUID id = tournament("t", 6, "box/sf");

		Map<String, Integer> most = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(most.get("box/sf")).isBetween(2, 6);
		assertThat(most).allSatisfy((entrant, games) -> {
			if (!entrant.equals("box/sf")) {
				assertThat(games).as(entrant + " allows itself one game by its machine").isEqualTo(1);
			}
		});
	}

	@Test
	void oneGameAtATimeWhenTheTournamentOrTheEngineSaysSo() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 6), 5);
		UUID strict = tournament("strict", 1, "box/sf");
		assertThat(playToTheEnd(strict, tournaments.start(strict, YOLO, T0)).get("box/sf")).isEqualTo(1);

		var others = new Tournaments(List.of(), PROPERTIES, UUID::randomUUID, new Effects());
		var two = new Clients().connect("box", new Limits(8, 8, 16), engine("sf", 1));
		for (int i = 1; i <= 5; i++) {
			two.connect("o" + i, OTHERS, Fakes.engine("e", "o" + i, 500, true));
		}
		others.lobby(two.lobby(), T0);
		UUID shy = view(others.create(settings("shy", 6), YOLO, T0)).id();
		others.enter(shy, YOLO, null, "box", "sf", T0);
		for (int i = 1; i <= 5; i++) {
			others.enter(shy, YOLO, null, "o" + i, "e", T0);
		}
		Effects started = others.start(shy, YOLO, T0);
		assertThat(started.launches).filteredOn(launch -> involves(launch.setup(), "box/sf")).hasSize(1);
	}

	@Test
	void theClientsBusyEnginesStillLimitTheGames() {
		connectBoxAnd(new Limits(5, 4, 16), engine("sf", null), 9);
		UUID id = tournament("t", 32, "box/sf");

		Map<String, Integer> most = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(most.get("box/sf")).isBetween(2, 4);
	}

	@Test
	void anEngineSharesItsGamesBetweenTournamentsTheEarlierFirst() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 4), 8, BIG);
		UUID first = view(tournaments.create(settings("first", 4), YOLO, T0)).id();
		UUID second = view(tournaments.create(settings("second", 4), YOLO, T0)).id();
		enter(first, "box", "sf");
		enter(second, "box", "sf");
		for (int i = 1; i <= 4; i++) {
			enter(first, "o" + i, "e");
			enter(second, "o" + (i + 4), "e");
		}

		Effects one = tournaments.start(first, YOLO, T0);
		Effects other = tournaments.start(second, YOLO, T0);

		long inFirst = one.launches.stream().filter(launch -> involves(launch.setup(), "box/sf")).count();
		long inSecond = other.launches.stream().filter(launch -> involves(launch.setup(), "box/sf")).count();
		assertThat(inFirst).isGreaterThan(1);
		assertThat(inFirst + inSecond).isLessThanOrEqualTo(4);
	}

	@Test
	void loweringTheLimitWhileRunningStartsNoMoreGamesAndEndsNone() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 6), 7, BIG);
		UUID id = tournament("t", 6, "box/sf");
		Effects start = tournaments.start(id, YOLO, T0);
		List<GameSetup> boxGames = start.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> involves(setup, "box/sf"))
			.toList();
		assertThat(boxGames).hasSizeGreaterThan(1);

		Effects lowered = tournaments.maxParallel(id, 1, YOLO, T0);

		assertThat(lowered.failure()).isNull();
		assertThat(lowered.aborts).isEmpty();
		assertThat(view(lowered).settings().maxParallel()).isEqualTo(1);
		assertThat(view(lowered).entries()).filteredOn(entry -> entry.id().equals("box/sf"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.maxParallel()).isEqualTo(1));
		Effects ended = tournaments.gameEnded(played(boxGames.getFirst()), T0);
		assertThat(ended.launches).as("box still plays more than one game").noneMatch(launch -> involves(launch.setup(), "box/sf"));
	}

	@Test
	void theLimitCanBeChangedOnlyWithinRangeAndNotAfterTheEnd() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 6), 1);
		UUID id = tournament("t", 6, "box/sf");

		assertThat(tournaments.maxParallel(id, 33, YOLO, T0).failure().status()).isEqualTo(400);
		assertThat(tournaments.maxParallel(id, -1, YOLO, T0).failure().status()).isEqualTo(400);
		assertThat(tournaments.maxParallel(id, null, YOLO, T0).failure().status()).isEqualTo(400);
		assertThat(tournaments.maxParallel(id, TournamentSettings.AUTO_PARALLEL, YOLO, T0).failure()).isNull();
		tournaments.start(id, YOLO, T0);
		assertThat(tournaments.maxParallel(id, 2, YOLO, T0).failure()).as("while it runs").isNull();
		assertThat(tournaments.cancel(id, YOLO, T0).failure()).isNull();
		assertThat(tournaments.maxParallel(id, 2, YOLO, T0).failure().status()).isEqualTo(409);
	}

	@Test
	void automaticGivesHalfTheCoresBetweenOneAndFour() {
		clients.connect("big", new Limits(8, 8, 16), engine("sf", null))
			.connect("small", new Limits(3, 2, 4), engine("sf", null))
			.connect("tiny", new Limits(2, 1, 2), engine("sf", null))
			.connect("old", new Limits(2, 1), engine("sf", null))
			.connect("capped", new Limits(8, 8, 16), engine("sf", 3));
		tournaments.lobby(clients.lobby(), T0);
		UUID id = view(tournaments.create(settings("auto", null), YOLO, T0)).id();
		for (String client : List.of("big", "small", "tiny", "old", "capped")) {
			enter(id, client, "sf");
		}

		TournamentView view = view(tournaments.view(id));

		assertThat(view.settings().maxParallel()).isEqualTo(TournamentSettings.AUTO_PARALLEL);
		assertThat(view.entries()).extracting(EntryView::id, EntryView::maxParallel)
			.containsExactly(org.assertj.core.groups.Tuple.tuple("big/sf", 4), org.assertj.core.groups.Tuple.tuple("small/sf", 2),
					org.assertj.core.groups.Tuple.tuple("tiny/sf", 1), org.assertj.core.groups.Tuple.tuple("old/sf", 1),
					org.assertj.core.groups.Tuple.tuple("capped/sf", 3));
	}

	@Test
	void settingsFromBeforeParallelGamesPlayOneGameAtATime() {
		TournamentSettings stored = settings("old", null);
		assertThat(stored.maxParallelFor(16)).isEqualTo(1);
		assertThat(stored.withDefaults(PROPERTIES).maxParallel()).isEqualTo(TournamentSettings.AUTO_PARALLEL);
		assertThat(stored.withDefaults(PROPERTIES).maxParallelFor(16)).isEqualTo(4);
		assertThat(settings("x", 40).withDefaults(PROPERTIES).problem(PROPERTIES)).hasValueSatisfying(
				failure -> assertThat(failure.field()).isEqualTo("maxParallel"));
	}

	@Test
	void theMachineLoadCountsTheBusyEnginesOfEachSidesClientAndKeepsItsPeak() {
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 3), 3, BIG);
		UUID id = tournament("t", 3, "box/sf");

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
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 3), 3, BIG);
		UUID id = tournament("t", 3, "box/sf");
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
		connectBoxAnd(new Limits(8, 8, 16), engine("sf", 6), 5);
		UUID id = view(tournaments.create(new TournamentSettings("t", null, null, null, null, false, null, null, 64, null,
				RoundMode.ROUND_BY_ROUND, null, null, null, null, null, null, 6), YOLO, T0)).id();
		enter(id, "box", "sf");
		for (int i = 1; i <= 5; i++) {
			enter(id, "o" + i, "e");
		}
		clients.disconnect("box");
		tournaments.lobby(clients.lobby(), T0);

		Effects start = tournaments.start(id, YOLO, T0);

		assertThat(start.launches).filteredOn(launch -> involves(launch.setup(), "box/sf")).hasSizeLessThanOrEqualTo(1);
	}

	/** Connects box with its engine and {@code others} clients o1, o2, ... with one engine e each. */
	private void connectBoxAnd(Limits limits, EngineDescription engine, int others) {
		connectBoxAnd(limits, engine, others, OTHERS);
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

	private static EngineDescription engine(String name, Integer parallel) {
		EngineDescription plain = Fakes.engine(name, "Stockfish 17", 500, true);
		return new EngineDescription(plain.name(), plain.idName(), plain.idAuthor(), plain.options(), parallel, 1L, 256L);
	}

	private Effects enter(UUID id, String client, String engine) {
		return tournaments.enter(id, YOLO, null, client, engine, T0);
	}

	private static TournamentSettings settings(String name, Integer maxParallel) {
		return new TournamentSettings(name, null, null, null, null, false, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, maxParallel);
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
