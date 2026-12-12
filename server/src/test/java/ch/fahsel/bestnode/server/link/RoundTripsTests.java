package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoundTripsTests {

	@Test
	void isZeroBeforeTheFirstAnswerThenTheMedianOfTheLatestSamples() {
		var roundTrips = new RoundTrips(3);
		assertThat(roundTrips.median()).isZero();

		long[][] pings = { { 0, 100 }, { 1000, 1300 }, { 2000, 2050 }, { 3000, 3500 }, { 4000, 4400 } };
		long[] medians = { 100, 200, 100, 300, 400 };
		for (int i = 0; i < pings.length; i++) {
			roundTrips.sent(i, pings[i][0]);
			assertThat(roundTrips.answered(i, pings[i][1])).isTrue();
			assertThat(roundTrips.median()).as("after answer %d", i).isEqualTo(medians[i]);
		}
	}

	@Test
	void ignoresUnknownAndRepeatedNonces() {
		var roundTrips = new RoundTrips(5);
		roundTrips.sent(1, 0);

		assertThat(roundTrips.answered(2, 10)).isFalse();
		assertThat(roundTrips.answered(1, 40)).isTrue();
		assertThat(roundTrips.answered(1, 900)).isFalse();
		assertThat(roundTrips.median()).isEqualTo(40);
	}
}
