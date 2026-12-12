package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.EngineDescription;
import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.server.game.FinishedGame;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.game.Interruption;
import ch.fahsel.bestnode.server.game.PlayedMove;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Round by round and available opponents (F11), on the state machine. */
class RoundModesTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(Duration.ofMinutes(10), 64);

	private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");

	private static final Limits DEFAULTS = new Limits(2, 1);

	private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1";

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES, Set.of(),
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final Clients clients = new Clients();

	private Effects lastStart;

	@Test
	void aNewTournamentPlaysRoundByRoundAndOldSettingsWithAvailableOpponents() {
		assertThat(settings("new", null, null).withDefaults(PROPERTIES).roundMode()).isEqualTo(RoundMode.ROUND_BY_ROUND);
		assertThat(settings("new", RoundMode.AVAILABLE_OPPONENTS, null).withDefaults(PROPERTIES).roundMode())
			.isEqualTo(RoundMode.AVAILABLE_OPPONENTS);
		var stored = new TournamentSettings("old", Format.ROUND_ROBIN, 60_000L, 1_000L, 1, false, Access.OPEN, List.of(),
				null, 600_000L, List.of(), 0L, null);
		assertThat(stored.roundByRound()).as("stored before F11").isFalse();
	}

	@Test
	void theModeCanBeChangedOnlyBeforeTheStart() {
		tournaments.lobby(clients.connect("a", "b").lobby(), T0);
		UUID id = view(tournaments.create(settings("t", null, null), T0)).id();

		assertThat(view(tournaments.update(id, settings("t", RoundMode.AVAILABLE_OPPONENTS, null), T0)).settings()
			.roundMode()).isEqualTo(RoundMode.AVAILABLE_OPPONENTS);
		tournaments.enter(id, "a", "engine", T0);
		tournaments.enter(id, "b", "engine", T0);
		tournaments.start(id, T0);
		assertThat(tournaments.update(id, settings("t", RoundMode.ROUND_BY_ROUND, null), T0).failure().status())
			.isEqualTo(409);
	}

	@Test
	void roundByRoundStartsTheNextRoundWhenEveryGameOfTheRoundHasEnded() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, null, "a", "b", "c", "d");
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
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		started(RoundMode.ROUND_BY_ROUND, null, "a", "b", "c", "d");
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
	void roundByRoundWaitsForAnAbsentEntryUntilItIsWithdrawn() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, null, "a", "b", "c", "d");
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();
		tournaments.gameEnded(played(first), T0);
		tournaments.gameEnded(played(second), T0);
		// Round 2 runs; a leaves during it, so its game does not count and waits to be played again.
		Effects absent = tournaments.lobby(clients.disconnect("a").lobby(), T0.plusSeconds(1));
		Effects.Timer timer = absent.timers.getFirst();
		Pairing ofA = view(tournaments.view(id)).games()
			.stream()
			.filter(pairing -> pairing.round() == 2 && pairing.involves("a/engine"))
			.findFirst()
			.orElseThrow();
		Pairing other = view(tournaments.view(id)).games()
			.stream()
			.filter(pairing -> pairing.round() == 2 && !pairing.involves("a/engine"))
			.findFirst()
			.orElseThrow();
		tournaments.gameEnded(notCounted(setupOf(id, ofA)), T0.plusSeconds(2));

		assertThat(tournaments.gameEnded(played(setupOf(id, other)), T0.plusSeconds(3)).launches)
			.as("round 2 waits for a").isEmpty();
		Effects withdrawn = tournaments.absenceDue(id, "a/engine", timer.since(), T0.plusSeconds(601));

		assertThat(withdrawn.launches).as("a's game of round 3 is forfeited, the other starts").singleElement()
			.satisfies(launch -> assertThat(launch.setup().round()).startsWith("3."));
	}

	@Test
	void roundByRoundNeverStartsALaterRoundWhileLimitsHoldUpTheReleasedOne() {
		tournaments.lobby(clients.connect("box", DEFAULTS, engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1))
			.connect("z", DEFAULTS, engines("z", 1))
			.connect("w", DEFAULTS, engines("w", 1))
			.lobby(), T0);
		UUID id = view(tournaments.create(settings("t", RoundMode.ROUND_BY_ROUND, null), T0)).id();
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "z/e1", "w/e1")) {
			String[] parts = entrant.split("/");
			assertThat(tournaments.enter(id, parts[0], parts[1], T0).failure()).isNull();
		}

		boolean[] ahead = playToTheEnd(id, tournaments.start(id, T0));

		assertThat(ahead[0]).as("a game of a later round started").isFalse();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void availableOpponentsStartsGamesOfLaterRoundsAsBefore() {
		tournaments.lobby(clients.connect("box", DEFAULTS, engines("box", 2))
			.connect("x", DEFAULTS, engines("x", 1))
			.connect("y", DEFAULTS, engines("y", 1))
			.connect("z", DEFAULTS, engines("z", 1))
			.connect("w", DEFAULTS, engines("w", 1))
			.lobby(), T0);
		UUID id = view(tournaments.create(settings("t", RoundMode.AVAILABLE_OPPONENTS, null), T0)).id();
		for (String entrant : List.of("box/e1", "x/e1", "box/e2", "y/e1", "z/e1", "w/e1")) {
			String[] parts = entrant.split("/");
			tournaments.enter(id, parts[0], parts[1], T0);
		}

		boolean[] ahead = playToTheEnd(id, tournaments.start(id, T0));

		assertThat(ahead[0]).isTrue();
		assertThat(view(tournaments.view(id)).status()).isEqualTo(TournamentStatus.FINISHED);
	}

	@Test
	void roundByRoundForfeitsAnUnresumedGameWithoutOvertimeOnceTheRestOfTheRoundIsDone() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, null, "a", "b", "c", "d");
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();

		Effects interrupted = tournaments.gameEnded(interrupted(first, Color.WHITE), T0);
		assertThat(interrupted.launches).isEmpty();
		assertThat(pairing(id, first.round()).status()).as("the other game still runs").isEqualTo(Pairing.Status.INTERRUPTED);

		Effects ended = tournaments.gameEnded(played(second), T0);

		assertThat(pairing(id, first.round()).status()).isEqualTo(Pairing.Status.FORFEIT);
		assertThat(pairing(id, first.round()).outcome()).isEqualTo(Outcome.BLACK_WINS);
		assertThat(ended.launches).hasSize(2).allMatch(launch -> launch.setup().round().startsWith("2."));
	}

	@Test
	void roundByRoundGivesAnUnresumedGameTheOvertimeOfTheRound() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, Duration.ofMinutes(30).toMillis(), "a", "b", "c", "d");
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();
		tournaments.gameEnded(interrupted(first, Color.WHITE), T0);

		Effects ended = tournaments.gameEnded(played(second), T0);

		assertThat(ended.launches).isEmpty();
		Effects.Overtime overtime = ended.overtimes.getFirst();
		assertThat(overtime.delay()).isEqualTo(Duration.ofMinutes(30));

		Effects due = tournaments.overtimeDue(id, overtime.since(), T0.plus(overtime.delay()));

		assertThat(pairing(id, first.round()).status()).isEqualTo(Pairing.Status.FORFEIT);
		assertThat(due.launches).hasSize(2).allMatch(launch -> launch.setup().round().startsWith("2."));
	}

	@Test
	void roundByRoundStartsTheNextRoundAfterAGameResumedInTheOvertime() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		UUID id = started(RoundMode.ROUND_BY_ROUND, Duration.ofMinutes(30).toMillis(), "a", "b", "c", "d");
		GameSetup first = lastStart.launches.get(0).setup();
		GameSetup second = lastStart.launches.get(1).setup();
		tournaments.gameEnded(interrupted(first, Color.WHITE), T0);
		Effects.Overtime overtime = tournaments.gameEnded(played(second), T0).overtimes.getFirst();

		Effects resumed = tournaments.resume(id, first.round(), T0.plusSeconds(60));
		GameSetup replacement = resumed.launches.getFirst().setup();

		assertThat(resumed.launches).singleElement();
		assertThat(replacement.startFen()).isEqualTo(AFTER_E4);
		assertThat(tournaments.overtimeDue(id, overtime.since(), T0.plus(overtime.delay())).launches)
			.as("the overtime ended with the resume").isEmpty();
		assertThat(tournaments.gameEnded(played(replacement), T0.plusSeconds(120)).launches).hasSize(2)
			.allMatch(launch -> launch.setup().round().startsWith("2."));
	}

	@Test
	void roundByRoundContinuesAfterARestartWithTheRoundItWasIn() {
		var entries = new ArrayList<Entry>();
		for (String client : List.of("a", "b", "c", "d")) {
			entries.add(new Entry(client, "engine", client + " 1.0", entries.size() + 1, Entry.Status.ACTIVE, null, null, T0));
		}
		TournamentSettings settings = settings("t", RoundMode.ROUND_BY_ROUND, null).withDefaults(PROPERTIES);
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
		var restarted = new Tournaments(List.of(stored), PROPERTIES, Set.of(), UUID::randomUUID, new Effects());

		Effects connected = restarted.lobby(new Clients().connect("a", "b", "c", "d").lobby(), T0);

		assertThat(connected.launches).as("the game of round 2 again, nothing of round 3").singleElement()
			.satisfies(launch -> assertThat(launch.setup().round()).isEqualTo("2.2.1"));
	}

	@Test
	void anEngineWaitingForTheNextRoundPlaysInAnotherTournament() {
		tournaments.lobby(clients.connect("a", "b", "c", "d").lobby(), T0);
		started(RoundMode.ROUND_BY_ROUND, null, "a", "b", "c", "d");
		Effects firstStart = lastStart;
		GameSetup ad = firstStart.launches.stream()
			.map(Effects.Launch::setup)
			.filter(setup -> setup.white().client().equals("a") || setup.black().client().equals("a"))
			.findFirst()
			.orElseThrow();
		UUID other = view(tournaments.create(settings("other", RoundMode.AVAILABLE_OPPONENTS, null), T0)).id();
		String partner = ad.white().client().equals("a") ? ad.black().client() : ad.white().client();
		tournaments.enter(other, "a", "engine", T0);
		tournaments.enter(other, partner, "engine", T0);
		assertThat(tournaments.start(other, T0).launches).as("both engines play in the first").isEmpty();

		Effects ended = tournaments.gameEnded(played(ad), T0);

		assertThat(ended.launches).singleElement()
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

	private UUID started(RoundMode mode, Long overtimeMs, String... clients) {
		UUID id = view(tournaments.create(settings("t", mode, overtimeMs), T0)).id();
		for (String client : clients) {
			assertThat(tournaments.enter(id, client, "engine", T0).failure()).isNull();
		}
		lastStart = tournaments.start(id, T0);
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

	private static TournamentSettings settings(String name, RoundMode mode, Long overtimeMs) {
		return new TournamentSettings(name, Format.ROUND_ROBIN, null, null, null, null, null, null, null, null, null,
				overtimeMs, mode);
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
