import type { SiteUpdateView } from './types';
import { clockTime } from './pause';
import { formatDuration } from './duration';
import { locale, t } from './i18n';

/** How long until `iso`, such as "2 h 10 min" or "4 min"; "now" once it has come. */
export function until(iso: string, now: number = Date.now()): string {
  const minutes = Math.ceil((new Date(iso).getTime() - now) / 60_000);
  if (minutes <= 0) {
    return t('until.now');
  }
  return formatDuration(minutes * 60_000);
}

/** A moment as the viewer reads it: "today at 03:00", "tomorrow at 03:00" or the date with the time. */
export function when(iso: string, now: number = Date.now(), time: (iso: string) => string = clockTime): string {
  const day = (ms: number) => new Date(ms).toDateString();
  const at = new Date(iso).getTime();
  if (day(at) === day(now)) {
    return t('when.today', { time: time(iso) });
  }
  if (day(at) === day(now + 86_400_000)) {
    return t('when.tomorrow', { time: time(iso) });
  }
  return t('when.date', { date: new Date(iso).toLocaleDateString(locale()), time: time(iso) });
}

/**
 * The yellow notice at the top centre for everyone (F27, F53), or null when there is nothing to say: games held for an
 * update, one scheduled, one that waits for older clients' games, or one that ended within the hour.
 */
export function updateNotice(view: SiteUpdateView | null | undefined, now: number = Date.now(),
  time: (iso: string) => string = clockTime): string | null {
  if (view?.hold) {
    return t('update.hold');
  }
  const update = view?.update;
  if (!update) {
    return null;
  }
  switch (update.state) {
    case 'scheduled':
      if (new Date(update.at).getTime() > now) {
        return t('update.scheduled', { when: when(update.at, now, time) });
      }
      return update.waitingGames > 0 ? t('update.waiting', { count: update.waitingGames }) : t('update.hold');
    case 'updating':
      return t('update.hold');
    case 'done':
      return t('update.done', { time: time(update.finishedAt ?? update.at) });
    case 'failed':
      return update.outcome ? t('update.failedWhy', { outcome: update.outcome }) : t('update.failed');
  }
}

/** A `datetime-local` value as an ISO instant in the viewer's time zone; null when empty or invalid. */
export function localToIso(value: string): string | null {
  if (!value) {
    return null;
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

/** An ISO instant as a `datetime-local` value in the viewer's time zone. */
export function isoToLocal(iso: string): string {
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
