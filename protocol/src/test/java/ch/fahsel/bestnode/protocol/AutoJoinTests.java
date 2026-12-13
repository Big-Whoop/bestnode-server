package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class AutoJoinTests {

	private final JsonMapper json = JsonMapper.builder().build();

	private static AutoJoin any() {
		return new AutoJoin(null, null, null, null, null, null, null, null, null);
	}

	@Test
	void anyIsValidAndJoinsOneTournamentAtOnce() {
		assertThat(any().problem()).isEmpty();
		assertThat(any().tournamentsAtOnce()).isEqualTo(1);
	}

	@Test
	void namesEachValueOutOfRange() {
		assertThat(new AutoJoin(List.of(), null, null, null, null, null, null, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.variants");
		assertThat(new AutoJoin(null, 0, null, null, null, null, null, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.minSecondsPerSide");
		assertThat(new AutoJoin(null, null, 86_401, null, null, null, null, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.maxSecondsPerSide");
		assertThat(new AutoJoin(null, 600, 60, null, null, null, null, null, null).problem()).get()
			.asString()
			.isEqualTo("autoJoin.minSecondsPerSide: at most maxSecondsPerSide");
		assertThat(new AutoJoin(null, null, null, 9, null, null, null, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.maxMultiPv");
		assertThat(new AutoJoin(null, null, null, null, null, List.of(" "), null, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.formats");
		assertThat(new AutoJoin(null, null, null, null, null, null, 0, null, null).problem()).get()
			.asString()
			.startsWith("autoJoin.maxGames");
		assertThat(new AutoJoin(null, null, null, null, null, null, null, 17, null).problem()).get()
			.asString()
			.startsWith("autoJoin.maxTournaments");
		assertThat(new AutoJoin(null, null, null, null, null, null, null, null, List.of("x".repeat(33))).problem())
			.get()
			.asString()
			.startsWith("autoJoin.owners");
		assertThat(new AutoJoin(null, 1, 86_400, 8, null, null, 100_000, 16, List.of("peter")).problem()).isEmpty();
	}

	@Test
	void anUnknownVariantIsReadAsAProblemNotAsMalformedJson() {
		AutoJoin read = json.readValue("{\"variants\":[\"standard\",\"crazyhouse\"]}", AutoJoin.class);

		assertThat(read.variants()).isEqualTo(Arrays.asList(Variant.STANDARD, null));
		assertThat(read.problem()).get().asString().startsWith("autoJoin.variants");
	}

	@Test
	void anOlderEngineDescriptionHasNoCriteria() {
		EngineDescription read = json.readValue("{\"name\":\"sf\",\"idName\":\"Stockfish\",\"options\":[]}",
				EngineDescription.class);

		assertThat(read.autoJoin()).isNull();
	}

	@Test
	void estimatesTheTimePerSideFromFortyMoves() {
		assertThat(AutoJoin.msPerSide(60_000, 0)).isEqualTo(60_000);
		assertThat(AutoJoin.msPerSide(180_000, 2_000)).isEqualTo(260_000);
		assertThat(AutoJoin.msPerSide(60_000, 600)).isEqualTo(84_000);
	}

	@Test
	void pondersFit() {
		assertThat(AutoJoin.Ponder.fits(null, true)).isTrue();
		assertThat(AutoJoin.Ponder.fits(AutoJoin.Ponder.ANY, false)).isTrue();
		assertThat(AutoJoin.Ponder.fits(AutoJoin.Ponder.ON, true)).isTrue();
		assertThat(AutoJoin.Ponder.fits(AutoJoin.Ponder.ON, false)).isFalse();
		assertThat(AutoJoin.Ponder.fits(AutoJoin.Ponder.OFF, true)).isFalse();
		assertThat(AutoJoin.Ponder.fits(AutoJoin.Ponder.OFF, false)).isTrue();
	}
}
