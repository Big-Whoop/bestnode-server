package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.TimeControl.At;
import ch.fahsel.bestnode.protocol.TimeControl.Stage;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TimeControlTests {

	private final JsonMapper json = JsonMapper.builder().build();

	private static final TimeControl TCEC = TimeControl
		.clock(List.of(new Stage(40, 7_200_000, 0), new Stage(null, 3_600_000, 15_000)));

	private static final TimeControl PERIOD = TimeControl.clock(List.of(new Stage(40, 300_000, 0)));

	@Test
	void baseAndIncrementIsOneOpenStage() {
		var fischer = new TimeControl(60_000, 1_000);
		assertThat(fischer.type()).isEqualTo(TimeControl.Type.CLOCK);
		assertThat(fischer.stages()).containsExactly(new Stage(null, 60_000, 1_000));
		assertThat(fischer.isFischer()).isTrue();
		assertThat(fischer.at(100)).isEqualTo(new At(0, null));
		assertThat(fischer.gainAfter(0)).isEqualTo(1_000);
	}

	@Test
	void aMessageFromBefore016ReadsAsOneOpenStage() {
		var read = json.readValue("{\"initialMs\":60000,\"incrementMs\":1000}", TimeControl.class);
		assertThat(read).isEqualTo(new TimeControl(60_000, 1_000));
	}

	@Test
	void stagesKeepStageOneInTheOldFields() {
		assertThat(TCEC.initialMs()).isEqualTo(7_200_000);
		assertThat(TCEC.incrementMs()).isZero();
		assertThat(TCEC.isFischer()).isFalse();
		assertThat(json.readValue(json.writeValueAsString(TCEC), TimeControl.class)).isEqualTo(TCEC);
	}

	@Test
	void theNextStagesTimeComesWithTheMoveThatCompletesAStage() {
		assertThat(TCEC.at(0)).isEqualTo(new At(0, 40));
		assertThat(TCEC.at(39)).isEqualTo(new At(0, 1));
		assertThat(TCEC.gainAfter(38)).isZero();
		assertThat(TCEC.gainAfter(39)).isEqualTo(3_600_000 + 0);
		assertThat(TCEC.at(40)).isEqualTo(new At(1, null));
		assertThat(TCEC.gainAfter(40)).isEqualTo(15_000);
	}

	@Test
	void aLastStageWithMovesRepeats() {
		assertThat(PERIOD.at(39)).isEqualTo(new At(0, 1));
		assertThat(PERIOD.gainAfter(39)).isEqualTo(300_000);
		assertThat(PERIOD.at(40)).isEqualTo(new At(0, 40));
		assertThat(PERIOD.at(85)).isEqualTo(new At(0, 35));
		assertThat(PERIOD.gainAfter(79)).isEqualTo(300_000);
	}

	@Test
	void timePerSideIsTodaysFormulaForOneOpenStage() {
		assertThat(new TimeControl(60_000, 1_000).timePerSide(40)).isEqualTo(60_000 + 40 * 1_000);
		assertThat(new TimeControl(60_000, 1_000).timePerSide(60)).isEqualTo(60_000 + 60 * 1_000);
		assertThat(TCEC.timePerSide(40)).isEqualTo(7_200_000 + 3_600_000);
		assertThat(TCEC.timePerSide(60)).isEqualTo(7_200_000 + 3_600_000 + 20 * 15_000);
		assertThat(TimeControl.moveTime(5_000).timePerSide(40)).isEqualTo(200_000);
	}

	@Test
	void moveTimeHasNoStages() {
		var moveTime = TimeControl.moveTime(5_000);
		assertThat(moveTime.isMoveTime()).isTrue();
		assertThat(moveTime.stages()).isNull();
		assertThat(moveTime.initialMs()).isEqualTo(5_000);
		assertThat(moveTime.gainAfter(3)).isZero();
		assertThat(json.readValue(json.writeValueAsString(moveTime), TimeControl.class)).isEqualTo(moveTime);
		assertThat(json.writeValueAsString(moveTime)).contains("\"type\":\"movetime\"");
	}

	@Test
	void oddsScaleTimesAndIncrementsButNotMoves() {
		assertThat(TCEC.scaled(50).stages())
			.containsExactly(new Stage(40, 3_600_000, 0), new Stage(null, 1_800_000, 7_500));
		assertThat(TimeControl.moveTime(1_000).scaled(150).moveTimeMs()).isEqualTo(1_500);
		assertThat(TCEC.scaled(100)).isSameAs(TCEC);
	}

	@Test
	void namesEachValueOutOfRange() {
		assertThat(TCEC.problem("timeControl", TimeControl.MIN_FIRST_STAGE_MS)).isEmpty();
		assertThat(TimeControl.clock(List.of(new Stage(null, 60_000, 0), new Stage(40, 60_000, 0)))
			.problem("timeControl", 1_000)).get().asString().startsWith("timeControl.stages: only the last");
		assertThat(TimeControl.clock(List.of(new Stage(201, 60_000, 0))).problem("timeControl", 1_000)).get()
			.asString()
			.startsWith("timeControl.stages.moves");
		assertThat(TimeControl.clock(List.of(new Stage(null, 500, 0))).problem("timeControl", 1_000)).get()
			.asString()
			.startsWith("timeControl.stages.timeMs");
		assertThat(TimeControl.clock(List.of(new Stage(null, 60_000, 60_001))).problem("timeControl", 1_000)).get()
			.asString()
			.startsWith("timeControl.stages.incrementMs");
		assertThat(TimeControl.moveTime(99).problem("timeControl", 1_000)).get()
			.asString()
			.startsWith("timeControl.moveTimeMs");
		var six = List.of(new Stage(1, 1_000, 0), new Stage(1, 0, 0), new Stage(1, 0, 0), new Stage(1, 0, 0),
				new Stage(1, 0, 0), new Stage(null, 0, 0));
		assertThat(TimeControl.clock(six).problem("timeControl", 1_000)).get().asString().contains("1 to 5 stages");
	}

	@Test
	void goAndAssignCarryTheNewFieldsOnlyWhenSet() {
		UUID game = UUID.randomUUID();
		String fischer = json.writeValueAsString(new Go(game, Color.WHITE, List.of(), 1, 2, 3, 4));
		assertThat(fischer).doesNotContain("movesToGo").doesNotContain("moveTimeMs");
		var go = new Go(game, Color.WHITE, List.of(), 1, 2, 0, 0, 12, null);
		assertThat(json.readValue(json.writeValueAsString(go), Message.class)).isEqualTo(go);
		var assign = new Assign(game, Color.BLACK, "sf", Notation.START_FEN, TCEC, "x", null, null, null, null, null,
				null, null, null, TCEC.scaled(200));
		assertThat(json.readValue(json.writeValueAsString(assign), Message.class)).isEqualTo(assign);
		assertThat(assign.timeControl(Color.BLACK)).isEqualTo(TCEC.scaled(200));
		assertThat(assign.timeControl(Color.WHITE)).isEqualTo(TCEC);
	}

	@Test
	void autoJoinSkipsMoveTimeOnlyWhenTold() {
		var any = new AutoJoin(null, null, null, null, null, null, null, null);
		var not = new AutoJoin(null, null, null, null, null, null, null, null, false);
		assertThat(any.fitsType(TimeControl.moveTime(1_000))).isTrue();
		assertThat(not.fitsType(TimeControl.moveTime(1_000))).isFalse();
		assertThat(not.fitsType(TCEC)).isTrue();
		assertThat(AutoJoin.msPerSide(new TimeControl(60_000, 1_000))).isEqualTo(AutoJoin.msPerSide(60_000, 1_000));
	}

	@Test
	void readsStagesAndATimePerMoveWithoutTheOldFields() {
		assertThat(json.readValue("{\"type\":\"clock\",\"stages\":[{\"moves\":40,\"timeMs\":300000}]}",
				TimeControl.class))
			.isEqualTo(TimeControl.clock(List.of(new Stage(40, 300_000, 0))));
		assertThat(json.readValue("{\"type\":\"movetime\",\"moveTimeMs\":5000}", TimeControl.class))
			.isEqualTo(TimeControl.moveTime(5_000));
	}
}
