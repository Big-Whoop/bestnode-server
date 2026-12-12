package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Limits;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What a game costs a client and whether games fit its limits (ADR 0019). */
class UsageTests {

	@Test
	void aSeatCostsOneLoadedAndOneBusyEngine() {
		assertThat(Usage.cost("a", "b", false)).isEqualTo(Map.of("a", new Usage.Cost(1, 1), "b", new Usage.Cost(1, 1)));
		assertThat(Usage.cost("a", "b", true)).isEqualTo(Map.of("a", new Usage.Cost(1, 1), "b", new Usage.Cost(1, 1)));
	}

	@Test
	void twoOwnEnginesTakeTurnsWithoutPonderingAndSearchTogetherWithIt() {
		assertThat(Usage.cost("a", "a", false)).isEqualTo(Map.of("a", new Usage.Cost(2, 1)));
		assertThat(Usage.cost("a", "a", true)).isEqualTo(Map.of("a", new Usage.Cost(2, 2)));
	}

	@Test
	void theDefaultsHoldOneGameAtATime() {
		var usage = new Usage(client -> client.equals("a") ? new Limits(2, 1) : new Limits(64, 64));

		assertThat(usage.fits("a", "a", false)).isTrue();
		assertThat(usage.fits("a", "a", true)).isFalse();
		usage.add("a", "b", false);

		assertThat(usage.fits("a", "c", false)).isFalse();
		assertThat(usage.fits("a", "a", false)).isFalse();
		assertThat(usage.fits("b", "c", false)).isTrue();
	}

	@Test
	void largerLimitsHoldSeveralGames() {
		var usage = new Usage(client -> client.equals("a") ? new Limits(4, 2) : new Limits(64, 64));

		usage.add("a", "b", false);
		assertThat(usage.fits("a", "c", false)).isTrue();
		assertThat(usage.fits("a", "a", false)).as("one own pairing next to one game").isTrue();
		assertThat(usage.fits("a", "a", true)).isFalse();
		usage.add("a", "c", false);
		assertThat(usage.fits("a", "d", false)).isFalse();
	}

	@Test
	void tellsWhenTwoOwnEnginesCanNeverMeet() {
		assertThat(Usage.whyOwnEnginesCannotMeet("a", new Limits(1, 1), false)).contains("1 loaded engine");
		assertThat(Usage.whyOwnEnginesCannotMeet("a", new Limits(2, 1), true)).contains("1 busy engine");
		assertThat(Usage.whyOwnEnginesCannotMeet("a", new Limits(2, 1), false)).isNull();
		assertThat(Usage.whyOwnEnginesCannotMeet("a", new Limits(2, 2), true)).isNull();
	}
}
