package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** When a series is due: local times in a named zone, across daylight saving (F34). */
class SeriesRuleTests {

	private static final List<String> EVERY_DAY = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");

	@Test
	void twentyHundredInZurichIsNineteenUtcInWinterAndEighteenInSummer() {
		var rule = new SeriesRule(EVERY_DAY, List.of("20:00"), "Europe/Zurich", "2026-12-01", null);

		assertThat(rule.next(Instant.parse("2026-12-15T12:00:00Z"))).contains(Instant.parse("2026-12-15T19:00:00Z"));
		assertThat(rule.next(Instant.parse("2027-07-01T12:00:00Z"))).contains(Instant.parse("2027-07-01T18:00:00Z"));
	}

	@Test
	void aTimeInTheSpringGapMovesForwardByTheGap() {
		var rule = new SeriesRule(EVERY_DAY, List.of("02:30"), "Europe/Zurich", "2027-03-01", null);

		// 2027-03-28 02:00 local jumps to 03:00: 02:30 becomes 03:30 CEST, 01:30 UTC
		assertThat(rule.next(Instant.parse("2027-03-27T12:00:00Z"))).contains(Instant.parse("2027-03-28T01:30:00Z"));
	}

	@Test
	void aTimeMovedByTheGapDoesNotHideALaterTimeOfTheSameDay() {
		var rule = new SeriesRule(EVERY_DAY, List.of("02:30", "03:00"), "Europe/Zurich", "2027-03-01", null);

		// 03:00 CEST is 01:00 UTC, before 02:30 moved to 03:30 CEST (01:30 UTC)
		assertThat(rule.upcoming(Instant.parse("2027-03-27T12:00:00Z"), 2))
			.containsExactly(Instant.parse("2027-03-28T01:00:00Z"), Instant.parse("2027-03-28T01:30:00Z"));
	}

	@Test
	void aTimeThatExistsTwiceInAutumnStartsOnceAtTheEarlierInstant() {
		var rule = new SeriesRule(EVERY_DAY, List.of("02:30"), "Europe/Zurich", "2027-10-01", null);

		// 2027-10-31 03:00 CEST falls back to 02:00 CET: 02:30 exists at 00:30 and 01:30 UTC
		Instant first = rule.next(Instant.parse("2027-10-30T12:00:00Z")).orElseThrow();
		assertThat(first).isEqualTo(Instant.parse("2027-10-31T00:30:00Z"));
		assertThat(rule.next(first)).contains(Instant.parse("2027-11-01T01:30:00Z"));
	}

	@Test
	void weekdaysTimesAndTheLastDateLimitTheStarts() {
		var rule = new SeriesRule(List.of("SUN", "wed"), List.of("21:00", "09:00"), "UTC", "2026-12-14", "2026-12-20");

		assertThat(rule.days()).containsExactly("wed", "sun");
		assertThat(rule.times()).containsExactly("09:00", "21:00");
		assertThat(rule.upcoming(Instant.parse("2026-12-14T00:00:00Z"), 10)).containsExactly(
				Instant.parse("2026-12-16T09:00:00Z"), Instant.parse("2026-12-16T21:00:00Z"),
				Instant.parse("2026-12-20T09:00:00Z"), Instant.parse("2026-12-20T21:00:00Z"));
		assertThat(rule.next(Instant.parse("2026-12-20T21:00:00Z"))).isEmpty();
	}

	@Test
	void theFirstDateHoldsBackEarlierStarts() {
		var rule = new SeriesRule(EVERY_DAY, List.of("20:00"), "UTC", "2027-01-10", null);

		assertThat(rule.next(Instant.parse("2026-12-15T00:00:00Z"))).contains(Instant.parse("2027-01-10T20:00:00Z"));
	}

	@Test
	void theShortestGapIsMeasuredAcrossTheWeek() {
		assertThat(new SeriesRule(EVERY_DAY, List.of("20:00"), "UTC", "2026-12-14", null).shortestGapMinutes())
			.isEqualTo(1440);
		assertThat(new SeriesRule(List.of("sun"), List.of("20:00"), "UTC", "2026-12-14", null).shortestGapMinutes())
			.isEqualTo(7 * 1440);
		assertThat(new SeriesRule(List.of("mon", "tue"), List.of("23:30", "00:15"), "UTC", "2026-12-14", null)
			.shortestGapMinutes()).isEqualTo(45);
	}

	@Test
	void problemsNameTheirField() {
		assertThat(new SeriesRule(List.of(), List.of("20:00"), "UTC", "2026-12-14", null).problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.days"));
		assertThat(new SeriesRule(List.of("mon"), List.of("25:00"), "UTC", "2026-12-14", null).problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.times"));
		assertThat(new SeriesRule(List.of("mon"), List.of("20:00"), "Mars/Olympus", "2026-12-14", null).problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.zone"));
		assertThat(new SeriesRule(List.of("mon"), List.of("20:00"), "+02:00", "2026-12-14", null).problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.zone"));
		assertThat(new SeriesRule(List.of("mon"), List.of("20:00"), "UTC", "14.12.2026", null).problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.first"));
		assertThat(new SeriesRule(List.of("mon"), List.of("20:00"), "UTC", "2026-12-14", "2026-12-01").problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.last"));
		assertThat(new SeriesRule(List.of("mon"), List.of("20:00"), "Europe/Zurich", "2026-12-14", null).problem())
			.isEmpty();
	}

	@Test
	void aCronExpressionReplacesDaysAndTimesInTheRulesZone() {
		var rule = new SeriesRule(EVERY_DAY, List.of("12:00"), "Europe/Zurich", "2026-12-14", null, "0 20 * * 1-5");

		assertThat(rule.days()).isEmpty();
		assertThat(rule.times()).isEmpty();
		assertThat(rule.problem()).isEmpty();
		// Friday 2026-12-18 at 20:00 CET, then Monday
		assertThat(rule.upcoming(Instant.parse("2026-12-18T12:00:00Z"), 2))
			.containsExactly(Instant.parse("2026-12-18T19:00:00Z"), Instant.parse("2026-12-21T19:00:00Z"));
		assertThat(rule.next(Instant.parse("2027-07-01T12:00:00Z"))).contains(Instant.parse("2027-07-01T18:00:00Z"));
		assertThat(rule.shortestGapMinutes()).isEqualTo(1440);
		assertThat(rule.severalPerDay()).isFalse();
	}

	@Test
	void aCronExpressionKeepsToTheFirstAndLastDate() {
		var rule = new SeriesRule(null, null, "UTC", "2027-01-10", "2027-01-31", "0 */6 * * sun");

		assertThat(rule.next(Instant.parse("2026-12-15T00:00:00Z"))).contains(Instant.parse("2027-01-10T00:00:00Z"));
		assertThat(rule.next(Instant.parse("2027-01-31T18:00:00Z"))).isEmpty();
		assertThat(rule.shortestGapMinutes()).isEqualTo(360);
		assertThat(rule.severalPerDay()).isTrue();
	}

	@Test
	void aCronExpressionMayStartAsOftenAsEveryMinute() {
		var everyFive = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "*/5 * * * *");
		assertThat(everyFive.problem()).isEmpty();
		assertThat(everyFive.shortestGapMinutes()).isEqualTo(5);
		assertThat(everyFive.severalPerDay()).isTrue();
		assertThat(everyFive.upcoming(Instant.parse("2026-12-15T10:02:30Z"), 2))
			.containsExactly(Instant.parse("2026-12-15T10:05:00Z"), Instant.parse("2026-12-15T10:10:00Z"));
		var everyMinute = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "* * * * *");
		assertThat(everyMinute.problem()).isEmpty();
		assertThat(everyMinute.shortestGapMinutes()).isEqualTo(1);
		assertThat(new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "0,30 20 * * *").shortestGapMinutes())
			.isEqualTo(30);
		var hourly = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "@hourly");
		assertThat(hourly.problem()).isEmpty();
		assertThat(hourly.shortestGapMinutes()).isEqualTo(60);
		assertThat(hourly.next(Instant.parse("2026-12-15T10:00:30Z"))).contains(Instant.parse("2026-12-15T11:00:00Z"));
	}

	@Test
	void aDailyCronExpressionIsOncePerDayByTheLocalClockAcrossDaylightSaving() {
		var rule = new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "0 20 * * *");

		// the spring change makes one gap 23 h of real time, still a day by the local clock
		assertThat(rule.shortestGapMinutes()).isEqualTo(1440);
		assertThat(rule.severalPerDay()).isFalse();
		assertThat(new SeriesRule(null, null, "Europe/Zurich", "2026-12-14", null, "0 20 1 * *").severalPerDay()).isFalse();
	}

	@Test
	void aStoredRuleWithoutCronReadsAsDaysAndTimes() {
		var json = JsonMapper.builder().build();
		var rule = json.readValue("""
				{"days":["mon"],"times":["20:00"],"zone":"UTC","first":"2026-12-14","last":null}""", SeriesRule.class);

		assertThat(rule).isEqualTo(new SeriesRule(List.of("mon"), List.of("20:00"), "UTC", "2026-12-14", null));
		assertThat(json.readValue(json.writeValueAsString(new SeriesRule(null, null, "UTC", "2026-12-14", null, "@daily")),
				SeriesRule.class).cron()).isEqualTo("@daily");
	}

	@Test
	void cronMacrosAndExtraSpacesAreRead() {
		assertThat(new SeriesRule(null, null, "UTC", "2026-12-14", null, "@WEEKLY").next(Instant.parse("2026-12-14T00:00:00Z")))
			.contains(Instant.parse("2026-12-20T00:00:00Z"));
		var spaced = new SeriesRule(null, null, "UTC", "2026-12-14", null, "  30   9  1 * * ");
		assertThat(spaced.cron()).isEqualTo("30 9 1 * *");
		assertThat(spaced.next(Instant.parse("2026-12-14T00:00:00Z"))).contains(Instant.parse("2027-01-01T09:30:00Z"));
	}

	@Test
	void cronProblemsNameTheCronField() {
		assertThat(new SeriesRule(null, null, "UTC", "2026-12-14", null, "0 0 20 * * *").problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.cron"));
		assertThat(new SeriesRule(null, null, "UTC", "2026-12-14", null, "61 * * * *").problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.cron"));
		assertThat(new SeriesRule(null, null, "UTC", "2026-12-14", "2026-12-20", "0 0 1 1 *").problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.cron"));
		assertThat(new SeriesRule(null, null, "UTC", "2026-12-14", null, " ").problem())
			.hasValueSatisfying(failure -> assertThat(failure.field()).isEqualTo("rule.days"));
	}

	@Test
	void aCronTimeAcrossDaylightSavingStartsOncePerDay() {
		var rule = new SeriesRule(null, null, "Europe/Zurich", "2027-03-01", null, "30 2 * * *");

		// as with days and times: 02:30 in the spring gap moves to 03:30 CEST, 02:30 in autumn is due once, the earlier
		assertThat(rule.upcoming(Instant.parse("2027-03-27T12:00:00Z"), 2))
			.containsExactly(Instant.parse("2027-03-28T01:30:00Z"), Instant.parse("2027-03-29T00:30:00Z"));
		assertThat(rule.upcoming(Instant.parse("2027-10-30T12:00:00Z"), 2))
			.containsExactly(Instant.parse("2027-10-31T00:30:00Z"), Instant.parse("2027-11-01T01:30:00Z"));
	}
}
