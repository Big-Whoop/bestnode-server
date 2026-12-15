package ch.fahsel.bestnode.server.tournament;

import static ch.fahsel.bestnode.server.account.Account.YOLO;
import static ch.fahsel.bestnode.server.tournament.Fakes.engine;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.protocol.AutoJoin;
import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.TimeControl;
import ch.fahsel.bestnode.protocol.TimeControl.Stage;
import ch.fahsel.bestnode.server.game.GameSetup;
import ch.fahsel.bestnode.server.tournament.Fakes.Clients;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The time controls of a tournament (F35): the setting, its checks, time odds and older clients. */
class TimeControlSettingsTests {

	private static final TournamentProperties PROPERTIES = new TournamentProperties(64, 10_000);

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00Z");

	private static final TimeControl TCEC = TimeControl
		.clock(List.of(new Stage(40, 7_200_000, 0), new Stage(null, 3_600_000, 15_000)));

	private final AtomicInteger ids = new AtomicInteger();

	private final Tournaments tournaments = new Tournaments(List.of(), PROPERTIES,
			() -> new UUID(0, ids.incrementAndGet()), new Effects());

	private final JsonMapper json = JsonMapper.builder().build();

	@Test
	void settingsFromBeforeF35ReadAsOneOpenStageAndAnswerWithBothForms() {
		var stored = json.readValue("{\"name\":\"Old\",\"initialMs\":60000,\"incrementMs\":1000}",
				TournamentSettings.class);
		assertThat(stored.timeControl()).isEqualTo(new TimeControl(60_000, 1_000));

		TournamentSettings created = view(create(settings("Cup", null, null, null))).settings();
		assertThat(created.timeControl()).isEqualTo(new TimeControl(60_000, 1_000));
		assertThat(created.initialMs()).isEqualTo(60_000);
		String written = json.writeValueAsString(created);
		assertThat(written).contains("\"initialMs\":60000").contains("\"timeControl\":{");
	}

	@Test
	void stagesAndTimePerMoveAreSettings() {
		TournamentSettings stages = view(create(settings("Stages", null, null, TCEC))).settings();
		assertThat(stages.timeControl()).isEqualTo(TCEC);
		assertThat(stages.initialMs()).isEqualTo(7_200_000);
		TournamentSettings perMove = view(create(settings("Per move", null, null, TimeControl.moveTime(5_000))))
			.settings();
		assertThat(perMove.timeControl().isMoveTime()).isTrue();
		assertThat(json.readValue(json.writeValueAsString(perMove), TournamentSettings.class).timeControl())
			.isEqualTo(TimeControl.moveTime(5_000));
	}

	@Test
	void namesTheFieldOfEachProblem() {
		assertRefused(create(settings("a", 60_000L, 1_000L, TCEC)), "timeControl");
		assertRefused(create(settings("b", null, null, TimeControl.clock(List.of(new Stage(null, 60_000, 0),
				new Stage(40, 60_000, 0))))), "timeControl.stages");
		assertRefused(create(settings("c", null, null, TimeControl.clock(List.of(new Stage(0, 60_000, 0),
				new Stage(null, 60_000, 0))))), "timeControl.stages.moves");
		assertRefused(create(settings("d", null, null, TimeControl.clock(List.of(new Stage(40, 500, 0),
				new Stage(null, 60_000, 0))))), "timeControl.stages.timeMs");
		assertRefused(create(settings("e", null, null, TimeControl.moveTime(50))), "timeControl.moveTimeMs");
		assertRefused(create(settings("f", 500L, null, null)), "initialMs");
		// the same two numbers in both forms are one time control
		assertThat(create(settings("g", 60_000L, 1_000L, new TimeControl(60_000, 1_000))).failure()).isNull();
	}

	@Test
	void eachSideOfAGamePlaysWithItsEntrantsOdds() {
		tournaments.lobby(new Clients().connect("a", "b").lobby(), T0);
		UUID id = view(create(settings("Odds", 60_000L, 1_000L, null))).id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		tournaments.enter(id, YOLO, null, "b", "engine", T0);

		assertRefused(tournaments.setOdds(id, "a/engine", 401, YOLO), "timeOdds");
		assertRefused(tournaments.setOdds(id, "a/engine", 24, YOLO), "timeOdds");
		assertThat(tournaments.setOdds(id, "nobody/engine", 200, YOLO).failure().status()).isEqualTo(404);
		TournamentSettings odds = view(tournaments.setOdds(id, "b/engine", 200, YOLO)).settings();
		assertThat(odds.timeOdds()).containsExactly(Map.entry("b/engine", 200));
		assertThat(odds.countsForRankings()).isFalse();
		assertThat(odds.withTimeOdds("b/engine", 100).timeOdds()).isEmpty();

		GameSetup setup = tournaments.start(id, YOLO, T0).launches.getFirst().setup();
		String white = setup.white().client() + "/engine";
		TimeControl doubled = new TimeControl(120_000, 2_000);
		assertThat(setup.timeControl(Color.WHITE))
			.isEqualTo(white.equals("b/engine") ? doubled : new TimeControl(60_000, 1_000));
		assertThat(setup.timeControl(Color.BLACK))
			.isEqualTo(white.equals("b/engine") ? new TimeControl(60_000, 1_000) : doubled);
		assertThat(tournaments.setOdds(id, "a/engine", 150, YOLO).failure().status()).isEqualTo(409);
	}

	@Test
	void anEditWithOnlyBaseAndIncrementKeepsTheStagesAndTheOdds() {
		tournaments.lobby(new Clients().connect("a", "b").lobby(), T0);
		UUID id = view(create(settings("Classical", null, null, TCEC))).id();
		tournaments.enter(id, YOLO, null, "a", "engine", T0);
		view(tournaments.setOdds(id, "a/engine", 200, YOLO));

		// what the form sends: stage 1 as base and increment, no odds
		var renamed = settings("Renamed", TCEC.initialMs(), TCEC.incrementMs(), null);
		TournamentSettings kept = view(tournaments.update(id, renamed, YOLO, T0)).settings();
		assertThat(kept.name()).isEqualTo("Renamed");
		assertThat(kept.timeControl()).isEqualTo(TCEC);
		assertThat(kept.timeOdds()).containsExactly(Map.entry("a/engine", 200));

		// an empty map removes the odds
		var cleared = new TournamentSettings("Renamed", null, TCEC.initialMs(), TCEC.incrementMs(), null, null, null, null,
				64, null, RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, null, null, null,
				null, null, Map.of());
		assertThat(view(tournaments.update(id, cleared, YOLO, T0)).settings().timeOdds()).isEmpty();

		// a request that sends base plus increment as timeControl replaces the stages, also with the same stage 1
		var fischerSent = settings("Renamed", null, null, new TimeControl(TCEC.initialMs(), TCEC.incrementMs()));
		assertThat(view(tournaments.update(id, fischerSent, YOLO, T0)).settings().timeControl())
			.isEqualTo(new TimeControl(TCEC.initialMs(), TCEC.incrementMs()));
		UUID perMove = view(create(settings("Per move", null, null, TimeControl.moveTime(60_000)))).id();
		assertThat(view(tournaments.update(perMove, settings("Per move", null, null, new TimeControl(60_000, 0)), YOLO,
				T0)).settings().timeControl()).isEqualTo(new TimeControl(60_000, 0));

		// another base is another time control
		TournamentSettings fischer = view(tournaments.update(id, settings("Renamed", 60_000L, 0L, null), YOLO, T0))
			.settings();
		assertThat(fischer.timeControl()).isEqualTo(new TimeControl(60_000, 0));
	}

	@Test
	void aFieldOfTheOtherTypeIsRefused() {
		assertThatThrownBy(() -> json.readValue(
				"{\"type\":\"movetime\",\"moveTimeMs\":5000,\"stages\":[{\"timeMs\":60000}]}", TimeControl.class))
			.hasMessageContaining("timeControl.stages");
		assertThatThrownBy(() -> json.readValue(
				"{\"stages\":[{\"timeMs\":60000}],\"moveTimeMs\":5000}", TimeControl.class))
			.hasMessageContaining("timeControl.moveTimeMs");
	}

	@Test
	void anOlderClientPlaysOnlyBaseAndIncrement() {
		tournaments.lobby(new Clients().connectOld("old", engine("old 1.0", 500, true)).connect("a").lobby(), T0);
		UUID stages = view(create(settings("Stages", null, null, TCEC))).id();
		assertThat(tournaments.enter(stages, YOLO, null, "old", "engine", T0).failure().reason())
			.contains("protocol 0.16 needed");
		UUID fischer = view(create(settings("Fischer", 60_000L, 0L, null))).id();
		assertThat(tournaments.enter(fischer, YOLO, null, "old", "engine", T0).failure()).isNull();
	}

	@Test
	void autoJoinSkipsTimePerMoveWhenTheEngineDoesNot() {
		var perMove = settings("Per move", null, null, TimeControl.moveTime(5_000)).withDefaults(PROPERTIES);
		var noMoveTime = new AutoJoin(null, null, null, null, null, null, null, null, false);
		assertThat(AutoJoins.mismatch(noMoveTime, perMove, null)).contains("time per move, which it does not play");
		assertThat(AutoJoins.mismatch(new AutoJoin(null, null, null, null, null, null, null, null), perMove, null))
			.isEmpty();
		// 5 s per move: 200 s per side
		assertThat(AutoJoins.mismatch(new AutoJoin(null, null, 199, null, null, null, null, null), perMove, null))
			.contains("a longer time control than it plays");
	}

	private Effects create(TournamentSettings settings) {
		return tournaments.create(settings, YOLO, T0);
	}

	private static TournamentSettings settings(String name, Long initialMs, Long incrementMs, TimeControl control) {
		return new TournamentSettings(name, null, initialMs, incrementMs, null, null, null, null, 64, null,
				RoundMode.AVAILABLE_OPPONENTS, null, null, null, null, null, null, null, null, null, null, null, null,
				control, null);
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
