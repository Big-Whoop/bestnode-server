package ch.fahsel.bestnode.server.tournament;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.scheduling.support.CronExpression;

/**
 * When a series has its occurrences (F34): on these weekdays at these local times, or whenever a cron expression
 * matches, in a time zone, from the first date to the last one. Due times are local times, so that 20:00 in Zurich stays 20:00 in summer and winter; a time
 * that does not exist on a day (spring forward) moves forward by the gap, a time that exists twice (fall back) is
 * the earlier one, as {@link ZonedDateTime#of} does.
 *
 * @param days the weekdays, {@code mon} to {@code sun}
 * @param times the local times {@code HH:MM}, 1 to {@value #MAX_TIMES}
 * @param zone an IANA time zone such as {@code Europe/Zurich}
 * @param first the date of the first possible start, {@code YYYY-MM-DD}
 * @param last the date of the last possible start, or {@code null} for none
 * @param cron a cron expression with five fields (minute, hour, day of month, month, day of week) or a macro such as
 *     {@code @daily}, read by Spring's {@link CronExpression}; when it is set, it replaces the days and times, which
 *     are then empty; {@code null} for days and times
 * @param backToBack {@code true} for a back-to-back series (F45, ADR 0061): each occurrence starts when the one before
 *     ends; days, times and cron are then empty, and the first date is not used
 * @param firstStart when the first occurrence of a back-to-back series starts, or {@code null}
 * @param firstAfter the running tournament after which the first occurrence of a back-to-back series starts, instead
 *     of a first start, or {@code null}
 * @param breakMinutes how long after the previous occurrence ended the next one starts, 0 to {@value #MAX_BREAK}, for
 *     a back-to-back series; {@code null} otherwise
 */
public record SeriesRule(List<String> days, List<String> times, String zone, String first, String last, String cron,
		Boolean backToBack, Instant firstStart, UUID firstAfter, Integer breakMinutes) {

	/** The longest break between two occurrences of a back-to-back series, in minutes. */
	static final int MAX_BREAK = 30;

	/** The most start times per day. */
	static final int MAX_TIMES = 24;

	private static final List<String> WEEKDAYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");

	private static final Pattern TIME = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

	/** Longer than a daylight saving gap: how far around a due time other local times could overtake it. */
	private static final Duration LOOK_AROUND = Duration.ofHours(2);

	/** How many starts of a cron expression its shortest gap is measured over. */
	private static final int GAP_SAMPLES = 9000;

	/** How many starts of a cron expression are looked at for two on one day. */
	private static final int DAY_SAMPLES = 400;

	/** The shortest gap between two starts of a cron expression, like {@value #MAX_TIMES} times a day. */
	static final int MIN_CRON_GAP_MINUTES = 60;

	public SeriesRule {
		cron = cron == null || cron.isBlank() ? null : cron.strip().replaceAll("\\s+", " ");
		backToBack = Boolean.TRUE.equals(backToBack) ? Boolean.TRUE : null;
		if (backToBack == null) {
			firstStart = null;
			firstAfter = null;
			breakMinutes = null;
		}
		else if (breakMinutes == null) {
			breakMinutes = 0;
		}
		if (cron != null) {
			days = null;
			times = null;
		}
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

	/** A rule by weekdays and local times. */
	public SeriesRule(List<String> days, List<String> times, String zone, String first, String last) {
		this(days, times, zone, first, last, null);
	}

	/** A rule by weekdays and local times, or by a cron expression. */
	public SeriesRule(List<String> days, List<String> times, String zone, String first, String last, String cron) {
		this(days, times, zone, first, last, cron, null, null, null, null);
	}

	/** A back-to-back rule (F45): the first start, or the running tournament after which it starts. */
	static SeriesRule ofBackToBack(Instant firstStart, UUID firstAfter, int breakMinutes, String zone, String last) {
		return new SeriesRule(null, null, zone, null, last, null, true, firstStart, firstAfter, breakMinutes);
	}

	/** Whether each occurrence starts when the one before ends (F45), instead of at due times. */
	boolean runsBackToBack() {
		return backToBack != null;
	}

	/** The break between two occurrences of a back-to-back series; zero for other rules. */
	Duration breakBetween() {
		return Duration.ofMinutes(breakMinutes == null ? 0 : breakMinutes);
	}

	/** Whether no occurrence may open any more at {@code now}: the last date has passed in the rule's zone. */
	boolean pastLast(Instant now) {
		return last != null && date(last).map(until -> !now.isBefore(until.plusDays(1).atStartOfDay(zoneId().orElseThrow())
			.toInstant())).orElse(false);
	}

	/** The first problem of the rule, if any, naming its field. */
	Optional<Failure> problem() {
		if (backToBack != null) {
			return backToBackProblem();
		}
		if (cron != null && cronExpression().isEmpty()) {
			return Optional.of(Failure.invalid("rule.cron",
					"five fields (minute hour day-of-month month day-of-week) or a macro such as @daily"));
		}
		if (cron == null && (days.isEmpty() || days.stream().anyMatch(day -> !WEEKDAYS.contains(day)))) {
			return Optional.of(Failure.invalid("rule.days", "at least one of mon, tue, wed, thu, fri, sat, sun"));
		}
		if (cron == null && (times.isEmpty() || times.size() > MAX_TIMES
				|| times.stream().anyMatch(time -> !TIME.matcher(time).matches()))) {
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
		if (cron != null && next(firstDay().minusNanos(1)).isEmpty()) {
			return Optional.of(Failure.invalid("rule.cron", "an expression that matches between the first and the last date"));
		}
		if (cron != null && shortestGapMinutes() < MIN_CRON_GAP_MINUTES) {
			return Optional.of(Failure.invalid("rule.cron",
					"starts at least " + MIN_CRON_GAP_MINUTES + " minutes apart, at most once an hour"));
		}
		return Optional.empty();
	}

	/** The first problem of a back-to-back rule (F45), naming its field; the first start's distance is checked elsewhere. */
	private Optional<Failure> backToBackProblem() {
		if (!days.isEmpty() || !times.isEmpty() || cron != null) {
			return Optional.of(Failure.invalid("rule", "back to back takes no days, times or cron expression"));
		}
		if (zoneId().isEmpty()) {
			return Optional.of(Failure.invalid("rule.zone", "an IANA time zone such as Europe/Zurich"));
		}
		if ((firstStart == null) == (firstAfter == null)) {
			return Optional.of(Failure.invalid("rule.firstStart", "a first start, or the running tournament it follows"));
		}
		if (breakMinutes < 0 || breakMinutes > MAX_BREAK) {
			return Optional.of(Failure.invalid("rule.breakMinutes", "0 to " + MAX_BREAK + " minutes"));
		}
		if (last != null && date(last)
			.filter(until -> firstStart == null || !until.isBefore(firstStart.atZone(zoneId().orElseThrow()).toLocalDate()))
			.isEmpty()) {
			return Optional.of(Failure.invalid("rule.last", "a date as YYYY-MM-DD, not before the first start"));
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

	/** The cron expression; empty when the rule has none or it does not parse. */
	Optional<CronExpression> cronExpression() {
		if (cron == null) {
			return Optional.empty();
		}
		String expression;
		if (cron.startsWith("@")) {
			expression = cron.toLowerCase(Locale.ROOT);
		}
		else if (cron.split(" ").length == 5) {
			// Spring's expressions have seconds first; starts are on the minute
			expression = "0 " + cron;
		}
		else {
			return Optional.empty();
		}
		try {
			return Optional.of(CronExpression.parse(expression));
		}
		catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	/** The first due time strictly after {@code after}, or empty when the last date has passed. Needs a valid rule. */
	Optional<Instant> next(Instant after) {
		if (cron != null) {
			return nextByCron(after);
		}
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

	/**
	 * The cron expression's next due time, matched against local times like days and times are: a local time in a
	 * spring gap moves forward by the gap, and a local time that exists twice in autumn is due once, at the earlier
	 * instant. Spring's own zoned matching would skip the first and start twice on the second.
	 */
	private Optional<Instant> nextByCron(Instant after) {
		ZoneId id = zoneId().orElseThrow();
		CronExpression expression = cronExpression().orElseThrow();
		Instant from = after.isBefore(firstDay()) ? firstDay().minusNanos(1) : after;
		LocalDate until = last == null ? null : date(last).orElseThrow();
		// a local time before {@code from} can lie after it once a gap moves it, and a later one before the first find
		LocalDateTime local = from.atZone(id).toLocalDateTime().minus(LOOK_AROUND);
		Instant best = null;
		LocalDateTime bestLocal = null;
		while (true) {
			local = expression.next(local);
			if (local == null || bestLocal != null && local.isAfter(bestLocal.plus(LOOK_AROUND))
					|| until != null && local.toLocalDate().isAfter(until)) {
				return Optional.ofNullable(best);
			}
			Instant due = ZonedDateTime.of(local, id).toInstant();
			if (due.isAfter(from) && (best == null || due.isBefore(best))) {
				best = due;
				bestLocal = local;
			}
		}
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

	/**
	 * The shortest time between two due times of a week, in minutes, by the local clock; for a cron expression, of its
	 * first {@value #GAP_SAMPLES} local due times in a year from the first date, or a year when it has fewer than two.
	 */
	long shortestGapMinutes() {
		if (cron != null) {
			long shortest = 366L * 1440;
			List<LocalDateTime> due = cronLocals(GAP_SAMPLES);
			for (int i = 1; i < due.size(); i++) {
				shortest = Math.min(shortest, Duration.between(due.get(i - 1), due.get(i)).toMinutes());
			}
			return shortest;
		}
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

	/** Whether a day can have more than one start, so that an occurrence's name needs its time as well. */
	boolean severalPerDay() {
		if (cron == null) {
			return times.size() > 1;
		}
		List<LocalDateTime> due = cronLocals(DAY_SAMPLES);
		for (int i = 1; i < due.size(); i++) {
			if (due.get(i).toLocalDate().equals(due.get(i - 1).toLocalDate())) {
				return true;
			}
		}
		return false;
	}

	/** Up to {@code count} local times the cron expression matches, from the first date and within a year of it. */
	private List<LocalDateTime> cronLocals(int count) {
		CronExpression expression = cronExpression().orElseThrow();
		LocalDateTime start = date(first).orElseThrow().atStartOfDay();
		LocalDateTime end = start.plusDays(366);
		List<LocalDateTime> due = new ArrayList<>();
		LocalDateTime local = expression.next(start.minusNanos(1));
		while (local != null && local.isBefore(end) && due.size() < count) {
			due.add(local);
			local = expression.next(local);
		}
		return due;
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
