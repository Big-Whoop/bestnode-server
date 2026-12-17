package ch.fahsel.bestnode.server.tournament;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PeriodTests {

	@Test
	void aGameJustBeforeMidnightUtcOnNewYearsEveBelongsToTheOldMonthAndYearAndTheSameWinter() {
		Instant before = Instant.parse("2026-12-31T23:59:00Z");
		Instant after = Instant.parse("2027-01-01T00:01:00Z");

		assertThat(Period.containing(Period.Kind.MONTH, before).key()).isEqualTo("2026-12");
		assertThat(Period.containing(Period.Kind.YEAR, before).key()).isEqualTo("2026");
		assertThat(Period.containing(Period.Kind.SEASON, before).key()).isEqualTo("2026-winter");
		assertThat(Period.containing(Period.Kind.MONTH, after).key()).isEqualTo("2027-01");
		assertThat(Period.containing(Period.Kind.YEAR, after).key()).isEqualTo("2027");
		assertThat(Period.containing(Period.Kind.SEASON, after).key()).isEqualTo("2026-winter");
	}

	@Test
	void seasonsAreMeteorologicalAndAWinterIsKeyedByTheYearItStarts() {
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-02-28")).key()).isEqualTo("2026-winter");
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-03-01")).key()).isEqualTo("2027-spring");
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-05-31")).key()).isEqualTo("2027-spring");
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-06-01")).key()).isEqualTo("2027-summer");
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-09-01")).key()).isEqualTo("2027-autumn");
		assertThat(Period.containing(Period.Kind.SEASON, LocalDate.parse("2027-11-30")).key()).isEqualTo("2027-autumn");

		Period winter = Period.of(Period.Kind.SEASON, "2026-winter");
		assertThat(winter.from()).isEqualTo(LocalDate.parse("2026-12-01"));
		assertThat(winter.to()).isEqualTo(LocalDate.parse("2027-03-01"));
		assertThat(winter.start()).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
		assertThat(winter.label()).isEqualTo("Winter 2026/27");
		assertThat(Period.of(Period.Kind.SEASON, "2027-summer").label()).isEqualTo("Summer 2027");
		assertThat(Period.of(Period.Kind.SEASON, "2099-winter").label()).isEqualTo("Winter 2099/00");
	}

	@Test
	void readsKeysAndStepsBetweenPeriods() {
		assertThat(Period.of(Period.Kind.MONTH, "2026-12").label()).isEqualTo("December 2026");
		assertThat(Period.of(Period.Kind.MONTH, "2026-12").next().key()).isEqualTo("2027-01");
		assertThat(Period.of(Period.Kind.MONTH, "2027-01").previous().key()).isEqualTo("2026-12");
		assertThat(Period.of(Period.Kind.SEASON, "2026-winter").next().key()).isEqualTo("2027-spring");
		assertThat(Period.of(Period.Kind.SEASON, "2026-winter").previous().key()).isEqualTo("2026-autumn");
		assertThat(Period.of(Period.Kind.YEAR, "2026").label()).isEqualTo("2026");
		assertThat(Period.of(Period.Kind.YEAR, "2026").next().key()).isEqualTo("2027");

		assertThat(Period.of(Period.Kind.MONTH, "2026-13")).isNull();
		assertThat(Period.of(Period.Kind.MONTH, "2026-1")).isNull();
		assertThat(Period.of(Period.Kind.SEASON, "2026-fall")).isNull();
		assertThat(Period.of(Period.Kind.YEAR, "26")).isNull();
		assertThat(Period.of(null, "2026")).isNull();
		assertThat(Period.Kind.of("week")).isNull();
		assertThat(Period.Kind.of("season")).isEqualTo(Period.Kind.SEASON);
	}

	@Test
	void holdsWhatEndsFromItsStartUpToButNotIncludingItsEnd() {
		Period december = Period.of(Period.Kind.MONTH, "2026-12");
		assertThat(december.holds(Instant.parse("2026-12-01T00:00:00Z"))).isTrue();
		assertThat(december.holds(Instant.parse("2026-12-31T23:59:59Z"))).isTrue();
		assertThat(december.holds(Instant.parse("2027-01-01T00:00:00Z"))).isFalse();
		assertThat(december.holds(Instant.parse("2026-11-30T23:59:59Z"))).isFalse();
	}
}
