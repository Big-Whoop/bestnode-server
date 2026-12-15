package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.AwayPlayer;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Player;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The tournaments as a state machine: requests, lobbies, games and timers with explicit times. */
class TournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void validatesTheSettings() {
		assertRefused(create(settings("x".repeat(81))), 400, "name");
		assertRefused(create(new TournamentSettings("t", null, 500L, null, null, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS)), 400,
				"initialMs");
		assertRefused(create(new TournamentSettings("t", null, null, 61_000L, null, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS)),
				400, "incrementMs");
		assertRefused(create(new TournamentSettings("t", null, null, null, 9, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS)), 400,
				"multiPv");
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, 65, null, RoundMode.AVAILABLE_OPPONENTS)), 400,
				"openSlots");
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, 64,
				List.of("8/8/8/8/8/8/8/8 w - - 0 1"), RoundMode.AVAILABLE_OPPONENTS)), 400, "startFens");
		// Mate on the board: no move to play.
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, 64,
				List.of("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"), RoundMode.AVAILABLE_OPPONENTS)), 400, "startFens");

		for (int wait : new int[] { 5, 9, 31 }) {
			assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, 64, null,
					RoundMode.AVAILABLE_OPPONENTS, null, null, null, wait)), 400, "followWaitSeconds");
		}
		assertThat(view(create(new TournamentSettings("No wait", null, null, null, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, 0))).settings().followWait()).isZero();

		TournamentView created = view(create(settings("Winter cup")));
		assertThat(created.settings().format()).isEqualTo(Format.ROUND_ROBIN);
		assertThat(created.settings().followWaitSeconds()).isEqualTo(20);
		assertThat(created.settings().initialMs()).isEqualTo(60_000);
		assertRefused(create(settings("winter CUP")), 400, "name");
	}

	@Test
	void entersOnlyConnectedAndCapableClientsIntoFreeOpenSlots() {
		lobby(clients.connect("a", "b", "c").connect("weak", Fakes.engine("weak 1", 2, false)).connect("bare",
				Fakes.engine("bare 1", 0, false)));
		UUID id = view(create(new TournamentSettings("t", null, null, null, 3, true, null, null, 3, null, RoundMode.AVAILABLE_OPPONENTS)))
			.id();

		assertRefused(tournaments.enter(id, YOLO, null, "nobody", "engine", T0), 422, null);
		assertRefused(tournaments.enter(id, YOLO, null, "gone", "engine", T0), 422, null);
		assertThat(tournaments.enter(id, YOLO, null, "weak", "engine", T0).failure().reason()).contains("MultiPV up to 2");
		assertThat(tournaments.enter(id, YOLO, null, "bare", "engine", T0).failure().reason()).contains("no MultiPV");
		assertThat(tournaments.enter(id, YOLO, null, "a", "engine", T0).failure()).isNull();
		assertThat(tournaments.enter(id, YOLO, null, "a", "engine", T0).failure().reason()).contains("already entered");
		lobby(clients.connect("weak", Fakes.engine("weak 2", 8, false)));
		assertThat(tournaments.enter(id, YOLO, null, "weak", "engine", T0).failure().reason()).contains("no Ponder");
		assertThat(tournaments.enter(id, YOLO, null, "b", "engine", T0).failure()).isNull();
		lobby(clients.connect("weak", Fakes.engine("weak 3", 8, true)));
		assertThat(tournaments.enter(id, YOLO, null, "weak", "engine", T0).failure()).isNull();
		lobby(clients.connect("bare", Fakes.engine("bare 2", 8, true)));
		assertThat(tournaments.enter(id, YOLO, null, "bare", "engine", T0).failure().reason()).contains("no open slot");
		assertRefused(tournaments.enter(UUID.randomUUID(), YOLO, null, "a", "engine", T0), 404, null);

		tournaments.start(id, YOLO, T0);
		assertRefused(tournaments.enter(id, YOLO, null, "bare", "engine", T0), 409, null);
	}

	@Test
	void allowsChangesOnlyBeforeTheStart() {
		lobby(clients.connect("a", "b", "c"));
		UUID id = view(create(settings("t"))).id();
		assertRefused(tournaments.start(id, YOLO, T0), 409, null);
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);
		tournaments.enter(id, YOLO, null, "c", "engine", T0);
		assertRefused(tournaments.update(id, new TournamentSettings("t", null, null, null, null, null, null, null, 2, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0), 400, "openSlots");
		assertThat(view(tournaments.update(id, settings("t2"), YOLO, T0)).settings().name()).isEqualTo("t2");
		assertRefused(tournaments.cancel(id, YOLO, T0), 409, null);
		assertThat(view(tournaments.remove(id, "c/engine", YOLO, T0)).entries()).extracting(EntryView::client).containsExactly("a", "b");

		assertThat(tournaments.start(id, YOLO, T0).failure()).isNull();

		assertRefused(tournaments.update(id, settings("t3"), YOLO, T0), 409, null);
		assertRefused(tournaments.start(id, YOLO, T0), 409, null);
		assertThat(tournaments.cancel(id, YOLO, T0).failure()).isNull();
		assertRefused(tournaments.cancel(id, YOLO, T0), 409, null);
		// the one built-in account is an admin, who deletes a tournament also after its start
		assertThat(tournaments.delete(id, YOLO).failure()).isNull();

		UUID other = view(create(settings("other"))).id();
		assertThat(tournaments.delete(other, YOLO).failure()).isNull();
		assertRefused(tournaments.view(other), 404, null);
	}

	@Test
	void raisingMultiPvRemovesEntriesThatCannotPlayIt() {
		lobby(clients.connect("a").connect("weak", Fakes.engine("weak 1", 2, false)));
		UUID id = view(create(settings("t"))).id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "weak", "engine", T0);

		Effects changed = tournaments.update(id, new TournamentSettings("t", null, null, null, 3, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS), YOLO, T0);

		assertThat(view(changed).entries()).extracting(EntryView::client).containsExactly("a");
		assertThat(changed.events).anyMatch(event -> event.type().equals(TournamentEvent.ENTRY)
				&& ((EntryView) event.data()).status().equals("removed"));
	}

	@Test
	void runsGamesInParallelOneGamePerClientUntilTheTournamentIsFinished() {
		lobby(clients.connect("a", "b", "c", "d"));
		UUID id = started("t", Format.ROUND_ROBIN, "a", "b", "c", "d");
		Effects start = lastStart;

		assertThat(start.launches).hasSize(2);
		assertThat(clientsOf(start.launches)).containsExactlyInAnyOrder("a", "b", "c", "d");
		assertThat(start.launches).allMatch(launch -> launch.setup().round().startsWith("1."));

		// Round 1: a-d, b-c. When a-d ends first, round 2's a game waits for its partner.
		List<Effects.Launch> playing = new ArrayList<>(start.launches);
		int finished = 0;
		while (!playing.isEmpty()) {
			Effects.Launch game = playing.removeFirst();
			Effects after = tournaments.gameEnded(played(game.setup(), Result.WHITE_WINS), T0);
			finished++;
			playing.addAll(after.launches);
			Set<String> busy = new java.util.HashSet<>();
			for (Effects.Launch launch : playing) {
				assertThat(busy.add(launch.setup().white().client())).isTrue();
				assertThat(busy.add(launch.setup().black().client())).isTrue();
			}
		}

		TournamentView view = view(tournaments.view(id));
		assertThat(finished).isEqualTo(6);
		assertThat(view.status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(view.games()).allMatch(pairing -> pairing.status() == Pairing.Status.PLAYED);
		assertThat(view.standings().standings()).extracting(Standings.Standing::played).containsOnly(3);
	}

	@Test
	void givesTheGamesTheTournamentsSettings() {
		lobby(clients.connect("a", "b"));
		UUID id = view(create(new TournamentSettings("Cup", Format.DOUBLE_ROUND_ROBIN, 30_000L, 0L, 2, true, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS)))
			.id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);

		Effects.Launch launch = tournaments.start(id, YOLO, T0).launches.getFirst();
		GameSetup setup = launch.setup();
		assertThat(launch.followWait()).hasSeconds(20);

		assertThat(setup.tournamentId()).isEqualTo(id);
		assertThat(setup.event()).isEqualTo("Cup");
		assertThat(setup.round()).isEqualTo("1.1.1");
		assertThat(setup.multiPv()).isEqualTo(2);
		assertThat(setup.ponder()).isTrue();
		assertThat(setup.timeControl().initialMs()).isEqualTo(30_000);
		assertThat(setup.startFen()).isEqualTo(Notation.START_FEN);
	}

	@Test
	void aClientWithRoomForOneGameIsInOneRunningTournamentAtATime() {
		lobby(clients.connect("a", "b", "c"));
		started("first", Format.ROUND_ROBIN, "a", "b");
		Effects first = lastStart;
		UUID second = view(create(new TournamentSettings("second", Format.ROUND_ROBIN, null, null, null, null, null, null,
				64, null, RoundMode.AVAILABLE_OPPONENTS))).id();
		assertThat(tournaments.enter(second, YOLO, null, "a", "engine", T0).failure()).isNotNull();
		tournaments.enter(second, YOLO, null, "c", "engine", T0);

		assertThat(first.launches).hasSize(1);
		// a's one thread is reserved for the first tournament (F22)
		assertThat(tournaments.enter(second, YOLO, null, "a", "engine", T0).failure().reason())
			.contains("a cannot carry one more game per entry");
		tournaments.gameEnded(played(first.launches.getFirst().setup(), Result.DRAW), T0);
		assertThat(tournaments.enter(second, YOLO, null, "a", "engine", T0).failure()).as("the first is over").isNull();
	}

	@Test
	void neverWithdrawsAnAbsentEntryAndStartsItsGamesWithoutItOnceNothingElseIsLeft() {
		lobby(clients.connect("a", "b", "c"));
		UUID id = started("t", Format.ROUND_ROBIN, "a", "b", "c");
		// Three entries: a bye each round. Round 1: a-bye, b-c.
		Effects.Launch bc = lastStart.launches.getFirst();
		Effects absent = lobby(clients.disconnect("a"), T0.plusSeconds(1));

		assertThat(absent.launches).isEmpty();
		assertThat(view(tournaments.view(id)).entries()).filteredOn(entry -> entry.client().equals("a"))
			.singleElement()
			.satisfies(entry -> {
				assertThat(entry.status()).isEqualTo("active");
				assertThat(entry.absentSince()).isEqualTo(T0.plusSeconds(1));
			});

		// b and c have nothing left but their games against a, which start without it (F12), one at a time: an engine
		// plays one game at a time, also while it is away.
		Effects after = tournaments.gameEnded(played(bc.setup(), Result.DRAW), T0.plusSeconds(3_600));
		Effects.Launch first = after.launches.getFirst();
		Effects next = tournaments.gameEnded(new FinishedGame(first.setup(), Result.BLACK_WINS, Termination.TIME_FORFEIT,
				"white's flag fell", List.of(), T0, T0, true), T0.plusSeconds(3_700));

		assertThat(List.of(after.launches, next.launches)).allSatisfy(launches -> assertThat(launches).singleElement()
			.satisfies(launch -> {
				GameSetup setup = launch.setup();
				Player away = setup.white().client().equals("a") ? setup.white() : setup.black();
				assertThat(away).isInstanceOf(AwayPlayer.class);
				assertThat(away.engine().name()).isEqualTo("engine");
			}));
		assertThat(view(tournaments.view(id)).entries()).allMatch(entry -> entry.status().equals("active"));
	}

	@Test
	void abortsTheGameOfAWithdrawnEntryAsLostAndKeepsPlayedGames() {
		lobby(clients.connect("a", "b"));
		UUID id = started("t", Format.DOUBLE_ROUND_ROBIN, "a", "b");
		GameSetup first = lastStart.launches.getFirst().setup();
		Effects next = tournaments.gameEnded(played(first, Result.WHITE_WINS), T0);
		GameSetup second = next.launches.getFirst().setup();

		Effects withdrawn = tournaments.remove(id, "b/engine", YOLO, T0);

		assertThat(withdrawn.aborts).singleElement().satisfies(abort -> {
			assertThat(abort.gameId()).isEqualTo(second.id());
			assertThat(abort.abort().loser()).isEqualTo(second.white().client().equals("b") ? Color.WHITE : Color.BLACK);
		});
		tournaments.gameEnded(new FinishedGame(second,
				second.white().client().equals("b") ? Result.BLACK_WINS : Result.WHITE_WINS, Termination.ABANDONED,
				"withdrawn", List.of(), T0, T0, true), T0);
		TournamentView view = view(tournaments.view(id));
		assertThat(view.status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(view.standings().standings().getFirst().entrant()).isEqualTo(first.white().client() + "/engine");
	}

	@Test
	void withdrawsOrRemovesAnEntryWhoseEngineLostACapabilityOrChanged() {
		lobby(clients.connect("a", "b", "c"));
		UUID running = started("running", Format.ROUND_ROBIN, "a", "b");
		UUID registering = view(create(new TournamentSettings("registering", null, null, null, 4, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS))).id();
		tournaments.enter(registering, YOLO, null, "c", "engine", T0);

		lobby(clients.connect("b", Fakes.engine("b 2.0", 500, true)), T0);
		lobby(clients.connect("c", Fakes.engine("c 1.0", 2, true)), T0);

		assertThat(view(tournaments.view(running)).entries()).filteredOn(entry -> entry.client().equals("b"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.withdrawnReason()).contains("changed from b 1.0 to b 2.0"));
		assertThat(view(tournaments.view(registering)).entries()).isEmpty();

		// The same engine on a new connection keeps its entry.
		lobby(clients.connect("a"), T0);
		assertThat(view(tournaments.view(running)).entries()).filteredOn(entry -> entry.client().equals("a"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.status()).isEqualTo("active"));
	}

	@Test
	void playsAGameAgainThatDidNotCountAndAbortsGamesOfACancelledTournament() {
		lobby(clients.connect("a", "b"));
		UUID id = started("t", Format.DOUBLE_ROUND_ROBIN, "a", "b");
		GameSetup first = lastStart.launches.getFirst().setup();

		Effects replay = tournaments.gameEnded(new FinishedGame(first, null, Termination.ABANDONED, "neither ready",
				List.of(), T0, T0, true), T0);

		assertThat(replay.launches).singleElement().satisfies(launch -> {
			assertThat(launch.setup().round()).isEqualTo("1.1.1");
			assertThat(launch.setup().id()).isNotEqualTo(first.id());
		});
		GameSetup again = replay.launches.getFirst().setup();

		Effects cancel = tournaments.cancel(id, YOLO, T0);
		assertThat(cancel.aborts).singleElement().satisfies(abort -> {
			assertThat(abort.gameId()).isEqualTo(again.id());
			assertThat(abort.abort().loser()).isNull();
		});
		Effects ended = tournaments.gameEnded(new FinishedGame(again, null, Termination.ABORTED, "cancelled", List.of(),
				T0, T0, true), T0);
		assertThat(ended.launches).isEmpty();
		assertThat(ended.writes).noneMatch(Effects.SaveGame.class::isInstance);
		TournamentView view = view(tournaments.view(id));
		assertThat(view.status()).isEqualTo(TournamentStatus.CANCELLED);
		assertThat(view.games()).extracting(Pairing::status)
			.containsExactly(Pairing.Status.ABORTED, Pairing.Status.PENDING);
		assertThat(view.games().getFirst().gameId()).as("the aborted game is not stored").isNull();
	}

	@Test
	void forfeitsAGameThatDidNotCountWhenAnEntryWasWithdrawnMeanwhile() {
		lobby(clients.connect("a", "b"));
		UUID id = started("t", Format.ROUND_ROBIN, "a", "b");
		GameSetup game = lastStart.launches.getFirst().setup();
		tournaments.remove(id, "b/engine", YOLO, T0);

		// the game ended before the abort arrived, without counting
		Effects ended = tournaments.gameEnded(new FinishedGame(game, null, Termination.ABANDONED, "neither ready",
				List.of(), T0, T0, true), T0);

		assertThat(ended.launches).isEmpty();
		TournamentView view = view(tournaments.view(id));
		assertThat(view.games()).singleElement().satisfies(pairing -> {
			assertThat(pairing.status()).isEqualTo(Pairing.Status.FORFEIT);
			assertThat(pairing.outcome()).isEqualTo(pairing.white().equals("a/engine") ? Outcome.WHITE_WINS : Outcome.BLACK_WINS);
		});
		assertThat(view.status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void playsAGameAgainThatWasInterruptedByARestart() {
		lobby(clients.connect("a", "b"));
		UUID id = started("t", Format.ROUND_ROBIN, "a", "b");
		Tournament stored = new Tournament(id, BergerTests.settings(Format.ROUND_ROBIN, List.of()),
				TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						UUID.randomUUID())));
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), PROPERTIES, UUID::randomUUID, restart);

		assertThat(restart.writes).singleElement()
			.isInstanceOfSatisfying(Effects.SavePairings.class, write -> assertThat(write.pairings().getFirst().status())
				.isEqualTo(Pairing.Status.PENDING));
		Effects connected = after.lobby(new Clients().connect("a", "b").lobby(), T0);
		assertThat(connected.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().round()).isEqualTo("1.1.1"));
	}

	@Test
	void forfeitsAGameInterruptedByARestartWhenAnEntryWasWithdrawn() {
		UUID id = UUID.randomUUID();
		Tournament stored = new Tournament(id, BergerTests.settings(Format.ROUND_ROBIN, List.of()),
				TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.WITHDRAWN, "removed", T0, T0, null)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						UUID.randomUUID())));
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), PROPERTIES, UUID::randomUUID, restart);
		Effects connected = after.lobby(new Clients().connect("a", "b").lobby(), T0);

		assertThat(connected.launches).isEmpty();
		TournamentView view = view(after.view(id));
		assertThat(view.games()).singleElement().satisfies(pairing -> {
			assertThat(pairing.status()).isEqualTo(Pairing.Status.FORFEIT);
			assertThat(pairing.outcome()).isEqualTo(Outcome.WHITE_WINS);
		});
		assertThat(view.status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void listsTheConnectedClientsWithTheirEngines() {
		lobby(clients.connect("a").connect("visitor", Fakes.engine("V 1", 4, false)));

		@SuppressWarnings("unchecked")
		List<ClientView> known = (List<ClientView>) tournaments.clients(YOLO).reply();

		assertThat(known).extracting(ClientView::name).containsExactly("a", "visitor");
		assertThat(known.get(0)).isEqualTo(new ClientView("a", true, Fakes.limits(1, 1),
				List.of(new EngineView("engine", "a 1.0", 500L, true, false, Fakes.FOOTPRINT, null, null, "a 1.0"))));
		assertThat(known.get(1)).isEqualTo(new ClientView("visitor", true, Fakes.limits(1, 1),
				List.of(new EngineView("engine", "V 1", 4L, false, false, Fakes.FOOTPRINT, null, null, "V 1"))));
	}

	private Effects lastStart;

	private UUID started(String name, Format format, String... entrants) {
		UUID id = view(create(new TournamentSettings(name, format, null, null, null, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS)))
			.id();
		for (String entrant : entrants) {
			assertThat(tournaments.enter(id, YOLO, null, entrant, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, YOLO, T0);
		assertThat(lastStart.failure()).isNull();
		return id;
	}

	private Effects lobby(Clients changed) {
		return lobby(changed, T0);
	}

	private Effects lobby(Clients changed, Instant at) {
		return tournaments.lobby(changed.lobby(), at);
	}

	private Effects create(TournamentSettings settings) {
		return tournaments.create(settings, YOLO, T0);
	}

	private static TournamentSettings settings(String name) {
		return new TournamentSettings(name, null, null, null, null, null, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS);
	}

	private static FinishedGame played(GameSetup setup, Result result) {
		return new FinishedGame(setup, result, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static List<String> clientsOf(List<Effects.Launch> launches) {
		return launches.stream()
			.flatMap(launch -> java.util.stream.Stream.of(launch.setup().white().client(), launch.setup().black().client()))
			.toList();
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}

	private static void assertRefused(Effects effects, int status, String field) {
		assertThat(effects.failure()).isNotNull();
		assertThat(effects.failure().status()).isEqualTo(status);
		if (field != null) {
			assertThat(effects.failure().field()).isEqualTo(field);
		}
	}
}
