import { t } from './i18n';
import { FORMATS } from './schedule';
import { andList, clockTime } from './pause';
import { until, when } from './update';
import { settingsShortForm } from './clock';
import type { Account, SeriesOccurrence, SeriesRule, SeriesState, SeriesView, Site, StartView, TournamentSettings } from './types';

/** The weekdays as a rule names them, Monday first. */
export const WEEKDAYS = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun'] as const;


/** The days of a rule in words: "Every day", "Mondays to Fridays", "Saturdays and Sundays" or "Every Mon, Wed and Fri". */
export function daysInWords(days: string[]): string {
  const set = WEEKDAYS.filter((day) => days.includes(day));
  if (set.length === 7) {
    return t('series.days.every');
  }
  if (set.join() === 'mon,tue,wed,thu,fri') {
    return t('series.days.weekdays');
  }
  if (set.join() === 'sat,sun') {
    return t('series.days.weekend');
  }
  return t('series.days.list', { days: list(set.map((day) => t(`day.${day}`))) });
}

/** A duration in minutes in words: "0 min", "45 min", "1 h", "1 h 30 min", "1 day", "2 days 3 h". */
export function minutesInWords(minutes: number): string {
  const days = Math.floor(minutes / 1440);
  const hours = Math.floor((minutes % 1440) / 60);
  const rest = minutes % 60;
  const parts = [
    days > 0 ? t('series.minutes.days', { count: days }) : '',
    hours > 0 ? t('duration.hours', { hours }) : '',
    rest > 0 ? t('duration.minutes', { minutes: rest }) : '',
  ];
  const words = parts.filter(Boolean).join(' ');
  return words || t('duration.minutes', { minutes: 0 });
}

/**
 * A series' rule in one line, as its page shows it: "Every day at 20:00, Europe/Zurich; opens 1 h before", with the
 * first and last dates when they matter.
 */
export function ruleInWords(rule: SeriesRule, opensBeforeMinutes: number, today: string = localDate(Date.now(), rule.zone)): string {
  if (rule.backToBack) {
    return backToBackInWords(rule, opensBeforeMinutes);
  }
  const opens = opensBeforeMinutes > 0 ? t('series.opens.before', { time: minutesInWords(opensBeforeMinutes) }) : t('series.opens.atStart');
  const from = rule.first && rule.first > today ? t('series.rule.from', { date: rule.first }) : '';
  const to = rule.last ? t('series.rule.until', { date: rule.last }) : '';
  const when = rule.cron ? t('series.rule.cron', { cron: rule.cron }) : t('series.rule.at', { days: daysInWords(rule.days), times: list(rule.times) });
  return t('series.rule.line', { when, zone: rule.zone, from, to, opens });
}

/**
 * A back-to-back rule in one line (F45): "Back to back, first start 2026-12-16 20:00 (Europe/Zurich), 5 min break;
 * the next opens when one starts".
 */
export function backToBackInWords(rule: SeriesRule, opensBeforeMinutes: number): string {
  const first = rule.firstStart
    ? t('series.b2b.first', { date: localDate(Date.parse(rule.firstStart), rule.zone), time: localClock(rule.firstStart, rule.zone), zone: rule.zone })
    : t('series.b2b.firstAfter');
  const pause = rule.breakMinutes ? t('series.b2b.break', { time: minutesInWords(rule.breakMinutes) }) : '';
  const to = rule.last ? t('series.rule.until', { date: rule.last }) : '';
  const opens = opensBeforeMinutes > 0 ? t('series.b2b.ahead', { time: minutesInWords(opensBeforeMinutes) }) : t('series.b2b.atStart');
  return t('series.b2b.line', { first, pause, to, opens });
}

/** The colour of a series' state badge: active is blue like running, paused amber, ended grey (spec F34). */
export function stateClass(state: SeriesState): string {
  switch (state) {
    case 'active':
      return 'text-info';
    case 'paused':
      return 'text-warning';
    default:
      return 'text-muted-foreground';
  }
}

/** A state in words, capitalised. */
export function stateWord(state: SeriesState): string {
  return t(`series.state.${state}`);
}

/** The date `YYYY-MM-DD` of a moment in a time zone. */
export function localDate(ms: number, zone: string): string {
  try {
    return new Intl.DateTimeFormat('en-CA', { timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(ms);
  } catch {
    return new Date(ms).toISOString().slice(0, 10);
  }
}

/** A moment as a local time `HH:MM` in a time zone. */
export function localClock(iso: string, zone: string): string {
  try {
    return new Intl.DateTimeFormat('en-GB', { timeZone: zone, hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(iso));
  } catch {
    return clockTime(iso);
  }
}

/** The browser's time zone, or UTC when it names none. */
export function browserZone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
}

/**
 * The recurrence settings' defaults (spec F34): every day at the next full hour in the browser's zone, from today, or
 * from tomorrow when that hour is past midnight.
 */
export function defaultRule(now: number = Date.now(), zone: string = browserZone()): SeriesRule {
  const next = now + 3_600_000 - (now % 3_600_000);
  return { days: [...WEEKDAYS], times: [localClock(new Date(next).toISOString(), zone)], zone, first: localDate(next, zone), last: null };
}

/** The local times typed in one field, such as "20:00, 21:30", sorted and without repeats. */
export function parseTimes(text: string): string[] {
  return [...new Set(text.split(/[\s,;]+/).map((each) => each.trim()).filter(Boolean).map(padTime))].sort();
}

function padTime(time: string): string {
  const match = /^(\d{1,2}):(\d{2})$/.exec(time);
  return match ? `${match[1].padStart(2, '0')}:${match[2]}` : time;
}

/**
 * The start of a registering tournament in one sentence (F34): "Starts automatically at 20:00 (in 1 h 12 min)." before
 * its start time, why it waits once the time has come, or empty when it has no start time.
 */
export function startLine(start: StartView | null | undefined, now: number = Date.now(), time: (iso: string) => string = clockTime): string {
  if (!start) {
    return '';
  }
  if (start.afterName) {
    return start.breakMinutes
      ? t('series.start.afterBreak', { name: start.afterName, time: minutesInWords(start.breakMinutes) })
      : t('series.start.after', { name: start.afterName });
  }
  if (start.waitingReason) {
    return start.until
      ? t('series.start.waitingUntil', { reason: start.waitingReason, time: time(start.until) })
      : t('series.start.waiting', { reason: start.waitingReason });
  }
  if (start.startsAt) {
    const due = new Date(start.startsAt).getTime() <= now;
    const left = due ? t('series.start.now') : t('series.start.in', { time: until(start.startsAt, now) });
    return start.breakMinutes
      ? t('series.start.atBreak', { time: time(start.startsAt), left, pause: minutesInWords(start.breakMinutes) })
      : t('series.start.at', { time: time(start.startsAt), left });
  }
  return '';
}

/** A start time in the tournament list's column "Starts": "today at 20:00", "tomorrow at 20:00" or the date and time. */
export function startsColumn(iso: string, now: number = Date.now(), time: (iso: string) => string = clockTime): string {
  return when(iso, now, time);
}

/** Whether the viewer may create series (F34): admins, and signed-in users when the site lets them. */
export function mayCreateSeries(account: Pick<Account, 'admin'> | null | undefined, site: Pick<Site, 'usersMayCreateSeries'> | null | undefined): boolean {
  return account != null && (account.admin || site?.usersMayCreateSeries === true);
}

/**
 * A series' template from a tournament's settings, as Clone takes them (F34): without "(copy)", without the start
 * time, the slots without their ids, and of the engine slots only those of the owner's own engines; the name of an
 * occurrence of another series without its date.
 */
export function templateOf(settings: TournamentSettings, owner: string | null, occurrence = false): TournamentSettings {
  const slots = settings.slots
    .filter((slot) => slot.user != null || owner == null || slot.engine?.client.startsWith(`${owner}/`))
    .map(({ engine, user, challenger }) => ({ ...(engine ? { engine } : { user }), ...(challenger && { challenger }) }));
  // an occurrence's name carries its date (and time), which each new occurrence adds again
  const name = settings.name.replace(/ \(copy\)$/, '').replace(occurrence ? / \d{4}-\d{2}-\d{2}( \d{2}:\d{2})?( \(\d+\))?$/ : /$^/, '');
  return { ...settings, name, slots, startsAt: null };
}

/** "a", "a and b", "a, b and c". */
function list(items: string[]): string {
  return andList(items);
}

/** How a series form says when it starts: by weekdays and times, by a cron expression, or back to back (F45). */
export type ScheduleMode = 'days' | 'cron' | 'backToBack';

/** The recurrence fields of a series form (F34), as typed. */
export interface RecurrenceForm {
  mode: ScheduleMode;
  cron: string;
  days: string[];
  times: string;
  zone: string;
  first: string;
  last: string;
  opensBefore: string;
  lateStart: string;
  waitForPrevious: boolean;
  /** Back to back: the first start as a local date and time `YYYY-MM-DDTHH:MM`, in the browser's zone. */
  firstStart: string;
  /** Back to back: the running tournament the first one follows, instead of the first start; empty for none. */
  firstAfter: string;
  /** Back to back: the break between two tournaments in minutes. */
  breakMinutes: string;
}

/**
 * The fields of a stored rule and its numbers; a cron rule keeps days and times of the defaults, so that switching to
 * them starts from something valid.
 */
export function recurrenceFormOf(rule: SeriesRule, opensBefore: number, lateStart: number, waitForPrevious: boolean): RecurrenceForm {
  const fallback = rule.cron || rule.backToBack ? defaultRule(Date.now(), rule.zone) : rule;
  return {
    mode: rule.backToBack ? 'backToBack' : rule.cron ? 'cron' : 'days',
    cron: rule.cron ?? '',
    days: fallback.days,
    times: fallback.times.join(', '),
    zone: rule.zone,
    first: rule.first ?? fallback.first ?? '',
    last: rule.last ?? '',
    opensBefore: String(opensBefore),
    lateStart: String(lateStart),
    waitForPrevious,
    // a datetime-local field reads in the browser's zone, so its default comes from there too
    firstStart: rule.firstStart ? isoToLocalInput(rule.firstStart) : defaultFirstStart(),
    firstAfter: rule.firstAfter ?? '',
    breakMinutes: String(rule.breakMinutes ?? 0),
  };
}

/** The default first start of a back-to-back series: the next full hour, in the browser's zone. */
export function defaultFirstStart(now: number = Date.now()): string {
  return isoToLocalInput(new Date(now + 3_600_000 - (now % 3_600_000)).toISOString());
}

/**
 * Where a back-to-back series stands, from its tournaments (F45): "#17 running, #18 open, starts when #17 ends", or
 * empty when neither runs nor is open.
 */
export function backToBackState(occurrences: SeriesOccurrence[]): string {
  const running = occurrences.find((each) => each.status === 'running');
  const open = occurrences.find((each) => each.status === 'registering');
  const short = (name?: string | null) => (name && /#\d+$/.test(name) ? name.slice(name.lastIndexOf('#')) : (name ?? ''));
  const parts = [
    running && t('series.b2bState.running', { name: short(running.name) }),
    open &&
      (running
        ? t('series.b2bState.openAfter', { name: short(open.name), running: short(running.name) })
        : t('series.b2bState.open', { name: short(open.name) })),
  ];
  return parts.filter(Boolean).join(', ');
}

/** An instant as the value of a `datetime-local` field in the browser's zone. */
export function isoToLocalInput(iso: string): string {
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

/** The rule the fields describe. */
export function ruleOfRecurrence(form: RecurrenceForm): SeriesRule {
  if (form.mode === 'backToBack') {
    const local = form.firstStart ? new Date(form.firstStart) : null;
    const firstStart = !form.firstAfter && local && !Number.isNaN(local.getTime()) ? local.toISOString() : null;
    return {
      days: [],
      times: [],
      zone: form.zone.trim(),
      first: null,
      last: form.last || null,
      backToBack: true,
      firstStart,
      firstAfter: form.firstAfter || null,
      breakMinutes: Number(form.breakMinutes || 0),
    };
  }
  if (form.mode === 'cron') {
    return { days: [], times: [], zone: form.zone.trim(), first: form.first, last: form.last || null, cron: form.cron.trim().replace(/\s+/g, ' ') };
  }
  return { days: form.days, times: parseTimes(form.times), zone: form.zone.trim(), first: form.first, last: form.last || null };
}

export const DAY_LABELS: Readonly<Record<string, string>> = Object.defineProperties(
  {} as Record<string, string>,
  Object.fromEntries(WEEKDAYS.map((day) => [day, { enumerable: true, get: () => t(`day.${day}`) }])),
);

/** A series' settings as the chips of its page's banner (Peter 2026-12-15); when it opens is in the rule's line. */
export function seriesChips(series: Pick<SeriesView, 'settings' | 'waitForPrevious'> & { rule?: SeriesRule }): string[] {
  const s = series.settings;
  const slots = s.slots.length + (s.openSlots ?? 0);
  return [
    FORMATS[s.format] ?? s.format,
    settingsShortForm(s),
    s.variant === 'chess960' ? t('common.chess960') : null,
    slots > 0 ? t('series.chip.slots', { count: slots }) : null,
    s.rated ? t('series.chip.rated') : null,
    s.autoJoin ? t('series.chip.autoJoin') : null,
    series.rule?.backToBack ? t('series.chip.backToBack') : null,
    series.rule?.backToBack && series.rule.breakMinutes ? t('series.chip.break', { minutes: series.rule.breakMinutes }) : null,
    !series.rule?.backToBack && series.waitForPrevious ? t('series.chip.waits') : null,
  ].filter((chip): chip is string => chip != null);
}

/** Who won the series' tournaments, most wins first, then who won first. */
export function winnersOf(occurrences: SeriesOccurrence[]): { name: string; wins: number }[] {
  const wins = new Map<string, number>();
  // occurrences come newest first; counting from the oldest keeps the first winner ahead on a tie
  for (const occurrence of [...occurrences].reverse()) {
    if (occurrence.winner && occurrence.status === 'finished') {
      wins.set(occurrence.winner, (wins.get(occurrence.winner) ?? 0) + 1);
    }
  }
  return [...wins].map(([name, count]) => ({ name, wins: count })).sort((a, b) => b.wins - a.wins);
}

/** The time left until `iso` as a countdown: `1:12` (hours and minutes), `3 d` beyond two days; null once come. */
export function countdown(iso: string, now: number = Date.now()): { value: string; unit: string } | null {
  const minutes = Math.ceil((new Date(iso).getTime() - now) / 60_000);
  if (minutes <= 0) {
    return null;
  }
  if (minutes >= 48 * 60) {
    return { value: String(Math.floor(minutes / (24 * 60))), unit: 'days' };
  }
  return { value: `${Math.floor(minutes / 60)}:${String(minutes % 60).padStart(2, '0')}`, unit: 'h : min' };
}
