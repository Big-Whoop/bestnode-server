package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Notation;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Several engines per client within its limits (F09, ADR 0019), on the state machine. */
class EnginesPerClientTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private static final Limits DEFAULTS = new Limits(2, 1);

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, () -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	@Test
	void entersASecondEngineOfAClientOnlyWhenItsEnginesCanMeet() {
		lobby(clients.connect("one", new Limits(1, 1), engines("one", 2))
			.connect("box", DEFAULTS, engines("box", 2))
			.connect("big", new Limits(2, 2), engines("big", 2)));
		UUID plain = create("plain", false);
		UUID pondering = create("pondering", true);

		assertThat(enter(plain, "one", "e1").failure()).isNull();
		assertThat(enter(plain, "one", "e2").failure().reason()).contains("only 1 loaded engine");
		assertThat(enter(plain, "box", "e1").failure()).isNull();
		assertThat(enter(plain, "box", "e2").failure()).as("the defaults let two engines meet without pondering").isNull();
		assertThat(enter(plain, "box", "nope").failure().reason()).contains("does not announce an engine nope");

		assertThat(enter(pondering, "box", "e1").failure()).isNull();
		assertThat(enter(pondering, "box", "e2").failure().reason()).contains("only 1 busy engine");
		assertThat(enter(pondering, "big", "e1").failure()).isNull();
		assertThat(enter(pondering, "big", "e2").failure()).isNull();

		assertThat(view(tournaments.view(plain)).entries()).extracting(EntryView::id)
			.containsExactly("one/e1", "box/e1", "box/e2");
	}

	@Test
	void switchingPonderingOnRemovesTheLaterEngineOfAClientThatCannotLetThemMeet() {
		lobby(clients.connect("box", DEFAULTS, engines("box", 2)).connect("other", DEFAULTS, engines("other", 1)));
		UUID id = create("t", false);
		enter(id, "box", "e1");
		enter(id, "other", "e1");
		enter(id, "box", "e2");

		Effects changed = tournaments.update(id, settings("t", true), YOLO, T0);

		assertThat(view(changed).entries()).extracting(EntryView::id).containsExactly("box/e1", "other/e1");
		assertThat(changed.events).anyMatch(event -> event.data() instanceof EntryView entry
				&& entry.id().equals("box/e2") && entry.status().equals("removed")
				&& entry.withdrawnReason().contains("1 busy engine"));
	}

	@Test
	void aReconnectWithLowerLimitsOrWithoutAnEngineWithdrawsTheLaterEntries() {
		lobby(clients.connect("box", new Limits(3, 1), engines("box", 3)).connect("other", DEFAULTS, engines("other", 1)));
		UUID id = create("t", false);
		enter(id, "box", "e1");
		enter(id, "box", "e2");
		enter(id, "box", "e3");
		enter(id, "other", "e1");
		tournaments.start(id, YOLO, T0);

		// e2 is no longer announced; the limits now let no two engines of box meet.
		lobby(clients.connect("box", new Limits(1, 1), Fakes.engine("e1", "box e1", 500, true),
				Fakes.engine("e3", "box e3", 500, true)));

		TournamentView view = view(tournaments.view(id));
		assertThat(view.entries()).filteredOn(entry -> entry.status().equals("active"))
			.extracting(EntryView::id)
			.containsExactly("box/e1", "other/e1");
		assertThat(view.entries()).filteredOn(entry -> entry.id().equals("box/e2"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.withdrawnReason()).contains("no longer announces e2"));
		assertThat(view.entries()).filteredOn(entry -> entry.id().equals("box/e3"))
			.singleElement()
			.satisfies(entry -> assertThat(entry.withdrawnReason()).contains("only 1 loaded engine"));
	}

	@Test
	void aClientWithFourEnginesAndTheDefaultsHoldsOneGameAtATimeAndItsEnginesMeet() {
		lobby(clients.connect("box", DEFAULTS, engines("box", 4))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1)));
		UUID id = create("t", false);
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "box/e3", "box/e4")) {
			String[] parts = entrant.split("/");
			assertThat(enter(id, parts[0], parts[1]).failure()).isNull();
		}

		Map<String, Integer> most = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		TournamentView view = view(tournaments.view(id));
		assertThat(view.status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(view.games()).hasSize(15).allMatch(pairing -> pairing.status() == Pairing.Status.PLAYED);
		assertThat(most).containsEntry("box", 1).containsEntry("x", 1).containsEntry("y", 1);
	}

	@Test
	void largerLimitsHoldTwoGamesAtOnceButNeverMore() {
		lobby(clients.connect("box", new Limits(4, 2), engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1))
			.connect("z", DEFAULTS, engines("z", 1)));
		UUID id = create("t", false);
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "z/e1")) {
			String[] parts = entrant.split("/");
			enter(id, parts[0], parts[1]);
		}

		Map<String, Integer> most = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
		assertThat(most.get("box")).isEqualTo(2);
	}

	@Test
	void theLimitsHoldAcrossTournaments() {
		lobby(clients.connect("box", DEFAULTS, engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1)));
		UUID first = create("first", false);
		enter(first, "box", "e1");
		enter(first, "x", "e1");
		UUID second = create("second", false);
		enter(second, "box", "e2");
		enter(second, "y", "e1");

		Effects one = tournaments.start(first, YOLO, T0);
		Effects other = tournaments.start(second, YOLO, T0);

		assertThat(one.launches).hasSize(1);
		assertThat(other.launches).as("box is busy with the first tournament").isEmpty();
		Effects after = tournaments.gameEnded(played(one.launches.getFirst().setup()), T0);
		assertThat(after.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().event()).isEqualTo("second"));
	}

	@Test
	void aClientWithoutLimitsPlaysOneGameAtATime() {
		lobby(clients.connect("old", Limits.ONE_GAME, engines("old", 1))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1)));
		UUID id = create("t", false);
		enter(id, "old", "e1");
		enter(id, "x", "e1");
		enter(id, "y", "e1");

		Map<String, Integer> most = playToTheEnd(id, tournaments.start(id, YOLO, T0));

		assertThat(most.get("old")).isEqualTo(1);
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void bindsAnEntryFromBeforeToTheOnlyEngineOrTheOneWithItsIdName() {
		UUID id = UUID.randomUUID();
		Tournament stored = new Tournament(id, settings("old", false).withDefaults(PROPERTIES), TournamentStatus.RUNNING, T0, T0, null,
				List.of(new Entry("solo", null, "solo 1.0", 1, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("multi", null, "Engine B", 2, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("lost", null, "Gone 1.0", 3, Entry.Status.ACTIVE, null, null, T0, null),
						new Entry("other", "e1", "other e1", 4, Entry.Status.ACTIVE, null, null, T0, null)),
				List.of(new Pairing(1, 1, 1, "solo", "multi", Notation.START_FEN, Pairing.Status.PENDING, null, null, null),
						new Pairing(1, 2, 1, "lost", "other/e1", Notation.START_FEN, Pairing.Status.PENDING, null, null,
								null)));
		var after = new Tournaments(List.of(stored), PROPERTIES, UUID::randomUUID, new Effects());

		Effects connected = after.lobby(new Clients().connect("solo", Fakes.engine("sf", "solo 1.0", 500, true))
			.connect("multi", DEFAULTS, Fakes.engine("a", "Engine A", 500, true), Fakes.engine("b", "Engine B", 500, true))
			.connect("lost", DEFAULTS, Fakes.engine("a", "Other", 500, true), Fakes.engine("b", "Other", 500, true))
			.connect("other", DEFAULTS, engines("other", 1))
			.lobby(), T0);

		TournamentView view = view(after.view(id));
		assertThat(view.entries()).extracting(EntryView::id).containsExactly("solo/sf", "multi/b", "lost", "other/e1");
		assertThat(view.entries().get(2).withdrawnReason()).isEqualTo("engine not identifiable");
		assertThat(view.games().getFirst().white()).isEqualTo("solo/sf");
		assertThat(connected.writes).filteredOn(Effects.BindEntry.class::isInstance).hasSize(2);
		assertThat(connected.events).anyMatch(event -> event.data() instanceof EntryView entry && entry.id().equals("solo")
				&& entry.status().equals("removed"));
		assertThat(connected.events).extracting(TournamentEvent::type).contains(TournamentEvent.PAIRING, TournamentEvent.STANDINGS);
		assertThat(connected.launches).singleElement()
			.satisfies(launch -> assertThat(launch.setup().black().engine().name()).isEqualTo("b"));
	}

	/** Plays every game as it starts, white winning; returns the most games each client held at once. */
	private Map<String, Integer> playToTheEnd(UUID id, Effects start) {
		Map<String, Integer> most = new HashMap<>();
		List<GameSetup> playing = new ArrayList<>(start.launches.stream().map(Effects.Launch::setup).toList());
		while (!playing.isEmpty()) {
			Map<String, Integer> now = new HashMap<>();
			for (GameSetup game : playing) {
				for (String client : new java.util.TreeSet<>(List.of(game.white().client(), game.black().client()))) {
					now.merge(client, 1, Integer::sum);
				}
			}
			now.forEach((client, games) -> most.merge(client, games, Math::max));
			GameSetup done = playing.removeFirst();
			tournaments.gameEnded(played(done), T0).launches.forEach(launch -> playing.add(launch.setup()));
		}
		assertThat(view(tournaments.view(id)).games()).noneMatch(pairing -> pairing.status() == Pairing.Status.PENDING);
		return most;
	}

	private static EngineDescription[] engines(String client, int count) {
		var engines = new EngineDescription[count];
		for (int i = 0; i < count; i++) {
			engines[i] = Fakes.engine("e" + (i + 1), client + " e" + (i + 1), 500, true);
		}
		return engines;
	}

	private Effects enter(UUID id, String client, String engine) {
		return tournaments.enter(id, YOLO, null, client, engine, T0);
	}

	private UUID create(String name, boolean ponder) {
		return view(tournaments.create(settings(name, ponder), YOLO, T0)).id();
	}

	private void lobby(Clients changed) {
		tournaments.lobby(changed.lobby(), T0);
	}

	private static TournamentSettings settings(String name, boolean ponder) {
		return new TournamentSettings(name, null, null, null, null, ponder, null, null, 64, null, RoundMode.AVAILABLE_OPPONENTS);
	}

	private static FinishedGame played(GameSetup setup) {
		return new FinishedGame(setup, Result.WHITE_WINS, Termination.NORMAL, "test", List.of(), T0, T0, true);
	}

	private static TournamentView view(Effects effects) {
		assertThat(effects.failure()).isNull();
		return (TournamentView) effects.reply();
	}
}
