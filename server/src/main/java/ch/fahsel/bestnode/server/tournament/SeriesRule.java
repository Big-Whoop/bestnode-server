package ch.fahsel.bestnode.server.tournament;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * When a series has its occurrences (F34): on these weekdays at these local times in a time zone, from the first
 * date to the last one. Due times are local times, so that 20:00 in Zurich stays 20:00 in summer and winter; a time
 * that does not exist on a day (spring forward) moves forward by the gap, a time that exists twice (fall back) is
 * the earlier one, as {@link ZonedDateTime#of} does.
 *
 * @param days the weekdays, {@code mon} to {@code sun}
 * @param times the local times {@code HH:MM}, 1 to {@value #MAX_TIMES}
 * @param zone an IANA time zone such as {@code Europe/Zurich}
 * @param first the date of the first possible start, {@code YYYY-MM-DD}
 * @param last the date of the last possible start, or {@code null} for none
 */
public record SeriesRule(List<String> days, List<String> times, String zone, String first, String last) {

	/** The most start times per day. */
	static final int MAX_TIMES = 24;

	private static final List<String> WEEKDAYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");

	private static final Pattern TIME = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

	public SeriesRule {
		days = days == null ? List.of()
				: days.stream().filter(Objects::nonNull).map(day -> day.strip().toLowerCase(Locale.ROOT)).distinct()
					.sorted((a, b) -> Integer.compare(WEEKDAYS.indexOf(a), WEEKDAYS.indexOf(b)))
					.toList();
		times = times == null ? List.of()
				: times.stream().filter(Objects::nonNull).map(String::strip).distinct().sorted().toList();
		zone = zone == null ? null : zone.strip();
		first = first == null ? null : first.strip();
		last = last == null || last.isBlank() ? null : last.strip();
	}

	/** The first problem of the rule, if any, naming its field. */
	Optional<Failure> problem() {
		if (days.isEmpty() || days.stream().anyMatch(day -> !WEEKDAYS.contains(day))) {
			return Optional.of(Failure.invalid("rule.days", "at least one of mon, tue, wed, thu, fri, sat, sun"));
		}
		if (times.isEmpty() || times.size() > MAX_TIMES || times.stream().anyMatch(time -> !TIME.matcher(time).matches())) {
			return Optional.of(Failure.invalid("rule.times", "1 to " + MAX_TIMES + " local times as HH:MM"));
		}
		if (zoneId().isEmpty()) {
			return Optional.of(Failure.invalid("rule.zone", "an IANA time zone such as Europe/Zurich"));
		}
		Optional<LocalDate> from = date(first);
		if (from.isEmpty()) {
			return Optional.of(Failure.invalid("rule.first", "a date as YYYY-MM-DD"));
		}
		if (last != null && date(last).filter(until -> !until.isBefore(from.get())).isEmpty()) {
			return Optional.of(Failure.invalid("rule.last", "a date as YYYY-MM-DD, not before the first one"));
		}
		return Optional.empty();
	}

	/** The rule's time zone; empty when it names none. */
	Optional<ZoneId> zoneId() {
		if (zone == null || !zone.contains("/") && !"UTC".equals(zone)) {
			return Optional.empty();
		}
		try {
			return Optional.of(ZoneId.of(zone));
		}
		catch (DateTimeException e) {
			return Optional.empty();
		}
	}

	/** The first due time strictly after {@code after}, or empty when the last date has passed. Needs a valid rule. */
	Optional<Instant> next(Instant after) {
		ZoneId id = zoneId().orElseThrow();
		LocalDate from = date(first).orElseThrow();
		LocalDate until = last == null ? null : date(last).orElseThrow();
		// a due time on the day before can lie after {@code after} when a gap moves it, so start a day early
		LocalDate day = after.atZone(id).toLocalDate().minusDays(1);
		if (day.isBefore(from)) {
			day = from;
		}
		List<LocalTime> locals = times.stream().map(LocalTime::parse).toList();
		for (int i = 0; i < 9; i++, day = day.plusDays(1)) {
			if (until != null && day.isAfter(until)) {
				return Optional.empty();
			}
			if (!days.contains(weekday(day.getDayOfWeek()))) {
				continue;
			}
			// sorted as instants: a time moved forward by a gap can pass a later local time of the same day
			LocalDate date = day;
			Optional<Instant> due = locals.stream()
				.map(time -> ZonedDateTime.of(date, time, id).toInstant())
				.filter(instant -> instant.isAfter(after))
				.min(Instant::compareTo);
			if (due.isPresent()) {
				return due;
			}
		}
		return Optional.empty();
	}

	/** The next {@code count} due times after {@code after}. */
	List<Instant> upcoming(Instant after, int count) {
		List<Instant> due = new ArrayList<>();
		Instant cursor = after;
		while (due.size() < count) {
			Optional<Instant> next = next(cursor);
			if (next.isEmpty()) {
				break;
			}
			due.add(next.get());
			cursor = next.get();
		}
		return due;
	}

	/** The shortest time between two due times of a week, in minutes, by the local clock. */
	long shortestGapMinutes() {
		List<Integer> week = new ArrayList<>();
		for (String day : days) {
			for (String time : times) {
				LocalTime local = LocalTime.parse(time);
				week.add(WEEKDAYS.indexOf(day) * 1440 + local.getHour() * 60 + local.getMinute());
			}
		}
		week.sort(null);
		long shortest = 7 * 1440;
		for (int i = 0; i < week.size(); i++) {
			int next = i + 1 < week.size() ? week.get(i + 1) : week.getFirst() + 7 * 1440;
			shortest = Math.min(shortest, next - week.get(i));
		}
		return shortest;
	}

	/** The date of a due time in the rule's zone, {@code YYYY-MM-DD}. */
	String localDate(Instant due) {
		return due.atZone(zoneId().orElseThrow()).toLocalDate().toString();
	}

	/** The local time of a due time in the rule's zone, {@code HH:MM}. */
	String localTime(Instant due) {
		LocalTime time = due.atZone(zoneId().orElseThrow()).toLocalTime();
		return String.format(Locale.ROOT, "%02d:%02d", time.getHour(), time.getMinute());
	}

	/** The start of the first date in the rule's zone. */
	Instant firstDay() {
		return date(first).orElseThrow().atStartOfDay(zoneId().orElseThrow()).toInstant();
	}

	private static String weekday(DayOfWeek day) {
		return WEEKDAYS.get(day.getValue() - 1);
	}

	private static Optional<LocalDate> date(String text) {
		if (text == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(LocalDate.parse(text));
		}
		catch (DateTimeParseException e) {
			return Optional.empty();
		}
	}
}
