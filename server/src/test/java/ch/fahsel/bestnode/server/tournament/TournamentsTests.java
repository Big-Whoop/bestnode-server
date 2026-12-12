package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The tournaments as a state machine: requests, lobbies, games and timers with explicit times. */
class TournamentsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(Duration.ofMinutes(10), 64);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, Set.of("a", "b"),
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void validatesTheSettings() {
		assertRefused(create(settings("x".repeat(81))), 400, "name");
		assertRefused(create(new TournamentSettings("t", null, 500L, null, null, null, null, null, null, null, null)), 400,
				"initialMs");
		assertRefused(create(new TournamentSettings("t", null, null, 61_000L, null, null, null, null, null, null, null)),
				400, "incrementMs");
		assertRefused(create(new TournamentSettings("t", null, null, null, 9, null, null, null, null, null, null)), 400,
				"multiPv");
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, 1, null, null)), 400,
				"maxEntrants");
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, null, 1_000L, null)),
				400, "absentTimeoutMs");
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, null, null,
				List.of("8/8/8/8/8/8/8/8 w - - 0 1"))), 400, "startFens");
		// Mate on the board: no move to play.
		assertRefused(create(new TournamentSettings("t", null, null, null, null, null, null, null, null, null,
				List.of("rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w KQkq - 1 3"))), 400, "startFens");

		TournamentView created = view(create(settings("Winter cup")));
		assertThat(created.settings().format()).isEqualTo(Format.ROUND_ROBIN);
		assertThat(created.settings().initialMs()).isEqualTo(60_000);
		assertThat(created.settings().absentTimeoutMs()).isEqualTo(600_000);
		assertRefused(create(settings("winter CUP")), 400, "name");
	}

	@Test
	void entersOnlyConnectedAllowedAndCapableClients() {
		lobby(clients.connect("a", "b", "c").connect("weak", Fakes.engine("weak 1", 2, false)).connect("bare",
				Fakes.engine("bare 1", 0, false)));
		UUID id = view(create(new TournamentSettings("t", null, null, null, 3, true, Access.CLOSED,
				List.of("a", "b", "weak", "bare", "gone"), 3, null, null)))
			.id();

		assertRefused(tournaments.enter(id, "nobody", "engine", T0), 422, null);
		assertRefused(tournaments.enter(id, "gone", "engine", T0), 422, null);
		assertRefused(tournaments.enter(id, "c", "engine", T0), 422, null);
		assertThat(tournaments.enter(id, "weak", "engine", T0).failure().reason()).contains("MultiPV up to 2");
		assertThat(tournaments.enter(id, "bare", "engine", T0).failure().reason()).contains("no MultiPV");
		assertThat(tournaments.enter(id, "a", "engine", T0).failure()).isNull();
		assertThat(tournaments.enter(id, "a", "engine", T0).failure().reason()).contains("already entered");
		lobby(clients.connect("weak", Fakes.engine("weak 2", 8, false)));
		assertThat(tournaments.enter(id, "weak", "engine", T0).failure().reason()).contains("no Ponder");
		assertThat(tournaments.enter(id, "b", "engine", T0).failure()).isNull();
		lobby(clients.connect("weak", Fakes.engine("weak 3", 8, true)));
		assertThat(tournaments.enter(id, "weak", "engine", T0).failure()).isNull();
		lobby(clients.connect("bare", Fakes.engine("bare 2", 8, true)));
		assertThat(tournaments.enter(id, "bare", "engine", T0).failure().reason()).contains("full");
		assertRefused(tournaments.enter(UUID.randomUUID(), "a", "engine", T0), 404, null);

		tournaments.start(id, T0);
		assertRefused(tournaments.enter(id, "bare", "engine", T0), 409, null);
	}

	@Test
	void allowsChangesOnlyBeforeTheStart() {
		lobby(clients.connect("a", "b", "c"));
		UUID id = view(create(settings("t"))).id();
		assertRefused(tournaments.start(id, T0), 409, null);
		tournaments.enter(id, "a", "engine", T0);
		tournaments.enter(id, "b", "engine", T0);
		tournaments.enter(id, "c", "engine", T0);
		assertRefused(tournaments.update(id, new TournamentSettings("t", null, null, null, null, null, null, null, 2,
				null, null), T0), 400, "maxEntrants");
		assertThat(view(tournaments.update(id, settings("t2"), T0)).settings().name()).isEqualTo("t2");
		assertRefused(tournaments.cancel(id, T0), 409, null);
		assertThat(view(tournaments.remove(id, "c/engine", T0)).entries()).extracting(EntryView::client).containsExactly("a", "b");

		assertThat(tournaments.start(id, T0).failure()).isNull();

		assertRefused(tournaments.update(id, settings("t3"), T0), 409, null);
		assertRefused(tournaments.delete(id), 409, null);
		assertRefused(tournaments.start(id, T0), 409, null);
		assertThat(tournaments.cancel(id, T0).failure()).isNull();
		assertRefused(tournaments.cancel(id, T0), 409, null);

		UUID other = view(create(settings("other"))).id();
		assertThat(tournaments.delete(other).failure()).isNull();
		assertRefused(tournaments.view(other), 404, null);
	}

	@Test
	void raisingMultiPvRemovesEntriesThatCannotPlayIt() {
		lobby(clients.connect("a").connect("weak", Fakes.engine("weak 1", 2, false)));
		UUID id = view(create(settings("t"))).id();
		tournaments.enter(id, "a", "engine", T0);
		tournaments.enter(id, "weak", "engine", T0);

		Effects changed = tournaments.update(id, new TournamentSettings("t", null, null, null, 3, null, null, null, null,
				null, null), T0);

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
		UUID id = view(create(new TournamentSettings("Cup", Format.DOUBLE_ROUND_ROBIN, 30_000L, 0L, 2, true, null, null,
				null, null, null)))
			.id();
		tournaments.enter(id, "a", "engine", T0);
		tournaments.enter(id, "b", "engine", T0);

		GameSetup setup = tournaments.start(id, T0).launches.getFirst().setup();

		assertThat(setup.tournamentId()).isEqualTo(id);
		assertThat(setup.event()).isEqualTo("Cup");
		assertThat(setup.round()).isEqualTo("1.1.1");
		assertThat(setup.multiPv()).isEqualTo(2);
		assertThat(setup.ponder()).isTrue();
		assertThat(setup.timeControl().initialMs()).isEqualTo(30_000);
		assertThat(setup.startFen()).isEqualTo(Notation.START_FEN);
	}

	@Test
	void aClientInTwoTournamentsPlaysOneGameAtATime() {
		lobby(clients.connect("a", "b", "c"));
		started("first", Format.ROUND_ROBIN, "a", "b");
		Effects first = lastStart;
		started("second", Format.ROUND_ROBIN, "a", "c");

		assertThat(first.launches).hasSize(1);
		assertThat(lastStart.launches).isEmpty();

		Effects after = tournaments.gameEnded(played(first.launches.getFirst().setup(), Result.DRAW), T0);

		assertThat(after.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().event()).isEqualTo("second"));
	}

	@Test
	void withdrawsAnEntryThatStaysAbsentAndForfeitsItsGames() {
		lobby(clients.connect("a", "b", "c"));
		UUID id = started("t", Format.ROUND_ROBIN, "a", "b", "c");
		// Three entries: a bye each round. Round 1: a-bye, b-c.
		Effects.Launch bc = lastStart.launches.getFirst();
		Effects absent = lobby(clients.disconnect("a"), T0.plusSeconds(1));

		assertThat(absent.timers).singleElement().satisfies(timer -> {
			assertThat(timer.entrant()).isEqualTo("a/engine");
			assertThat(timer.delay()).isEqualTo(Duration.ofMinutes(10));
		});
		Effects.Timer timer = absent.timers.getFirst();

		// Back in time: the timer finds the absence over and does nothing.
		lobby(clients.connect("a"), T0.plusSeconds(60));
		assertThat(tournaments.absenceDue(id, "a/engine", timer.since(), T0.plusSeconds(601)).events).isEmpty();

		// Away again, for good this time.
		Effects again = lobby(clients.disconnect("a"), T0.plusSeconds(120));
		Effects.Timer second = again.timers.getFirst();
		assertThat(tournaments.absenceDue(id, "a/engine", timer.since(), T0.plusSeconds(721)).events).isEmpty();
		Effects withdrawn = tournaments.absenceDue(id, "a/engine", second.since(), T0.plusSeconds(720));

		TournamentView view = view(tournaments.view(id));
		assertThat(view.entries()).filteredOn(entry -> entry.client().equals("a"))
			.singleElement()
			.satisfies(entry -> {
				assertThat(entry.status()).isEqualTo("withdrawn");
				assertThat(entry.withdrawnReason()).startsWith("absent");
			});
		assertThat(view.games()).filteredOn(pairing -> pairing.involves("a/engine") && !pairing.bye())
			.allMatch(pairing -> pairing.status() == Pairing.Status.FORFEIT)
			.allMatch(pairing -> pairing.outcome() == (pairing.white().equals("a/engine") ? Outcome.BLACK_WINS : Outcome.WHITE_WINS));
		assertThat(withdrawn.events).extracting(TournamentEvent::type).contains(TournamentEvent.STANDINGS);

		// b-c is played; then nothing is left.
		Effects last = tournaments.gameEnded(played(bc.setup(), Result.DRAW), T0.plusSeconds(800));
		assertThat(last.launches).isEmpty();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void abortsTheGameOfAWithdrawnEntryAsLostAndKeepsPlayedGames() {
		lobby(clients.connect("a", "b"));
		UUID id = started("t", Format.DOUBLE_ROUND_ROBIN, "a", "b");
		GameSetup first = lastStart.launches.getFirst().setup();
		Effects next = tournaments.gameEnded(played(first, Result.WHITE_WINS), T0);
		GameSetup second = next.launches.getFirst().setup();

		Effects withdrawn = tournaments.remove(id, "b/engine", T0);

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
		UUID registering = view(create(new TournamentSettings("registering", null, null, null, 4, null, null, null, null,
				null, null))).id();
		tournaments.enter(registering, "c", "engine", T0);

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

		Effects cancel = tournaments.cancel(id, T0);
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
		tournaments.remove(id, "b/engine", T0);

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
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.ACTIVE, null, null, T0)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						UUID.randomUUID())));
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), PROPERTIES, Set.of(), UUID::randomUUID, restart);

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
				List.of(new Entry("a", "engine", "a 1.0", 1, Entry.Status.ACTIVE, null, null, T0),
						new Entry("b", "engine", "b 1.0", 2, Entry.Status.WITHDRAWN, "removed", T0, T0)),
				List.of(new Pairing(1, 1, 1, "a/engine", "b/engine", Notation.START_FEN, Pairing.Status.PLAYING, null, null,
						UUID.randomUUID())));
		var restart = new Effects();

		var after = new Tournaments(List.of(stored), PROPERTIES, Set.of(), UUID::randomUUID, restart);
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
	void listsKnownClientsWithTheirEngines() {
		lobby(clients.connect("a").connect("visitor", Fakes.engine("V 1", 4, false)));

		@SuppressWarnings("unchecked")
		List<ClientView> known = (List<ClientView>) tournaments.clients().reply();

		assertThat(known).extracting(ClientView::name).containsExactly("a", "b", "visitor");
		assertThat(known.get(0)).isEqualTo(new ClientView("a", "token", true, new Limits(1, 1),
				List.of(new EngineView("engine", "a 1.0", 500L, true))));
		assertThat(known.get(1).connected()).isFalse();
		assertThat(known.get(2)).isEqualTo(new ClientView("visitor", "name", true, new Limits(1, 1),
				List.of(new EngineView("engine", "V 1", 4L, false))));
	}

	private Effects lastStart;

	private UUID started(String name, Format format, String... entrants) {
		UUID id = view(create(new TournamentSettings(name, format, null, null, null, null, null, null, null, null, null)))
			.id();
		for (String entrant : entrants) {
			assertThat(tournaments.enter(id, entrant, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, T0);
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
		return tournaments.create(settings, T0);
	}

	private static TournamentSettings settings(String name) {
		return new TournamentSettings(name, null, null, null, null, null, null, null, null, null, null);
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
