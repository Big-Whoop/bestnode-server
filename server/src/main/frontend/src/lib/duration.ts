import { t } from './i18n';
import { clockTime } from './pause';
import { when } from './update';
import type { TournamentStatus } from './types';

/** What a tournament's duration is taken from: its status and when it started and ended. */
export interface Timed {
  status?: TournamentStatus | null;
  startedAt?: string | null;
  endedAt?: string | null;
}

/** A length of time in words: "under 1 min", "42 min", "3 h 5 min", "2 d 4 h". */
export function formatDuration(ms: number): string {
  const minutes = Math.floor(Math.max(0, ms) / 60_000);
  if (minutes < 1) {
    return t('duration.underMinute');
  }
  if (minutes < 60) {
    return t('duration.minutes', { minutes });
  }
  const hours = Math.floor(minutes / 60);
  if (hours < 24) {
    const rest = minutes % 60;
    return rest > 0 ? t('duration.hoursMinutes', { hours, minutes: rest }) : t('duration.hours', { hours });
  }
  const days = Math.floor(hours / 24);
  const rest = hours % 24;
  return rest > 0 ? t('duration.daysHours', { days, hours: rest }) : t('duration.days', { days });
}

/**
 * How long a tournament took from its start to its end, or how long it has been running; null before its start
 * (also for one cancelled before it started). Pauses count: it is the time on the wall.
 */
export function durationMs(tournament: Timed, now: number = Date.now()): number | null {
  if (!tournament.startedAt) {
    return null;
  }
  const start = Date.parse(tournament.startedAt);
  if (tournament.endedAt) {
    return Date.parse(tournament.endedAt) - start;
  }
  return tournament.status === 'running' ? now - start : null;
}

/** The duration for a list: "3 h 5 min", while it runs "running 42 min"; null before its start. */
export function durationShort(tournament: Timed, now: number = Date.now()): string | null {
  const ms = durationMs(tournament, now);
  if (ms == null) {
    return null;
  }
  return tournament.endedAt ? formatDuration(ms) : t('duration.running', { duration: formatDuration(ms) });
}

/**
 * The duration with its start and end for the tournament page: "3 h 5 min, today at 14:03 to 17:08", while it runs
 * "42 min so far, since today at 14:03"; null before its start.
 */
export function durationLine(tournament: Timed, now: number = Date.now(), time: (iso: string) => string = clockTime): string | null {
  const ms = durationMs(tournament, now);
  if (ms == null) {
    return null;
  }
  const start = when(tournament.startedAt!, now, time);
  if (!tournament.endedAt) {
    return t('duration.soFar', { duration: formatDuration(ms), start });
  }
  const sameDay = new Date(tournament.startedAt!).toDateString() === new Date(tournament.endedAt).toDateString();
  const end = sameDay ? time(tournament.endedAt) : when(tournament.endedAt, now, time);
  return t('duration.fromTo', { duration: formatDuration(ms), start, end });
}
