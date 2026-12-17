package ch.fahsel.bestnode.server.tournament;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A period of the rankings (F51, ADR 0066): a calendar month, a meteorological season or a calendar year, bounded at
 * midnight UTC. A season is keyed by the year in which it starts: {@code 2026-winter} is December 2026 to February
 * 2027.
 *
 * @param kind month, season or year
 * @param key its key, such as {@code 2026-12}, {@code 2026-winter} or {@code 2026}
 * @param from its first day, inclusive
 * @param to the day after its last, exclusive
 */
record Period(Kind kind, String key, LocalDate from, LocalDate to) {

	/** The kinds of periods besides all time. */
	enum Kind {

		MONTH("month"), SEASON("season"), YEAR("year");

		private final String value;

		Kind(String value) {
			this.value = value;
		}

		/** The name in URLs and the API. */
		String value() {
			return value;
		}

		/** The kind named {@code value} in URLs and the API, or {@code null}. */
		static Kind of(String value) {
			for (Kind kind : values()) {
				if (kind.value.equals(value)) {
					return kind;
				}
			}
			return null;
		}
	}

	private static final String[] SEASONS = { "winter", "spring", "summer", "autumn" };

	private static final Pattern MONTH_KEY = Pattern.compile("(\\d{4})-(\\d{2})");

	private static final Pattern SEASON_KEY = Pattern.compile("(\\d{4})-(winter|spring|summer|autumn)");

	private static final Pattern YEAR_KEY = Pattern.compile("\\d{4}");

	/** The period of {@code kind} that holds {@code instant}. */
	static Period containing(Kind kind, Instant instant) {
		return containing(kind, LocalDate.ofInstant(instant, ZoneOffset.UTC));
	}

	/** The period of {@code kind} that holds {@code day}. */
	static Period containing(Kind kind, LocalDate day) {
		return switch (kind) {
			case MONTH -> month(YearMonth.from(day));
			case YEAR -> year(day.getYear());
			case SEASON -> {
				// December belongs to the winter that starts in its year, January and February to the one before
				int month = day.getMonthValue();
				int year = month <= 2 ? day.getYear() - 1 : day.getYear();
				yield season(year, month == 12 || month <= 2 ? 0 : month / 3);
			}
		};
	}

	/** The period of {@code kind} with {@code key}, or {@code null} when the key is not one. */
	static Period of(Kind kind, String key) {
		if (kind == null || key == null) {
			return null;
		}
		return switch (kind) {
			case MONTH -> {
				Matcher matcher = MONTH_KEY.matcher(key);
				int month = matcher.matches() ? Integer.parseInt(matcher.group(2)) : 0;
				yield month >= 1 && month <= 12 ? month(YearMonth.of(Integer.parseInt(matcher.group(1)), month)) : null;
			}
			case SEASON -> {
				Matcher matcher = SEASON_KEY.matcher(key);
				yield matcher.matches()
						? season(Integer.parseInt(matcher.group(1)), List.of(SEASONS).indexOf(matcher.group(2)))
						: null;
			}
			case YEAR -> YEAR_KEY.matcher(key).matches() ? year(Integer.parseInt(key)) : null;
		};
	}

	private static Period month(YearMonth month) {
		return new Period(Kind.MONTH, month.toString(), month.atDay(1), month.plusMonths(1).atDay(1));
	}

	private static Period year(int year) {
		return new Period(Kind.YEAR, Integer.toString(year), LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1));
	}

	/** Season {@code index} (0 winter, 1 spring, 2 summer, 3 autumn) that starts in {@code year}. */
	private static Period season(int year, int index) {
		LocalDate from = index == 0 ? LocalDate.of(year, 12, 1) : LocalDate.of(year, 3 * index, 1);
		return new Period(Kind.SEASON, year + "-" + SEASONS[index], from, from.plusMonths(3));
	}

	/** The period of the same kind before this one. */
	Period previous() {
		return containing(kind, from.minusDays(1));
	}

	/** The period of the same kind after this one. */
	Period next() {
		return containing(kind, to);
	}

	/** When it begins, inclusive. */
	Instant start() {
		return from.atStartOfDay(ZoneOffset.UTC).toInstant();
	}

	/** When it ends, exclusive. */
	Instant end() {
		return to.atStartOfDay(ZoneOffset.UTC).toInstant();
	}

	/** Whether {@code instant} lies in it. */
	boolean holds(Instant instant) {
		return !instant.isBefore(start()) && instant.isBefore(end());
	}

	/** How it is shown: {@code December 2026}, {@code Winter 2026/27}, {@code 2026}. */
	String label() {
		return switch (kind) {
			case MONTH -> from.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + from.getYear();
			case YEAR -> Integer.toString(from.getYear());
			case SEASON -> {
				String name = key.substring(key.indexOf('-') + 1);
				String title = Character.toUpperCase(name.charAt(0)) + name.substring(1);
				yield from.getMonth() == Month.DECEMBER
						? title + " " + from.getYear() + "/" + String.format("%02d", (from.getYear() + 1) % 100)
						: title + " " + from.getYear();
			}
		};
	}
}
