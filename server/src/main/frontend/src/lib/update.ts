import type { SiteUpdate } from './types';
import { clockTime } from './pause';

/** How long until `iso`, such as "2 h 10 min" or "4 min"; "now" once it has come. */
export function until(iso: string, now: number = Date.now()): string {
  const minutes = Math.ceil((new Date(iso).getTime() - now) / 60_000);
  if (minutes <= 0) {
    return 'now';
  }
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  return hours > 0 ? `${hours} h${rest > 0 ? ` ${rest} min` : ''}` : `${rest} min`;
}

/** A moment as the viewer reads it: "today at 03:00", "tomorrow at 03:00" or the date with the time. */
export function when(iso: string, now: number = Date.now(), time: (iso: string) => string = clockTime): string {
  const day = (ms: number) => new Date(ms).toDateString();
  const at = new Date(iso).getTime();
  if (day(at) === day(now)) {
    return `today at ${time(iso)}`;
  }
  if (day(at) === day(now + 86_400_000)) {
    return `tomorrow at ${time(iso)}`;
  }
  return `${new Date(iso).toLocaleDateString()} at ${time(iso)}`;
}

/**
 * The yellow notice at the top centre for everyone (F27), or null when there is nothing to say: scheduled, under way,
 * or ended within the hour.
 */
export function updateNotice(update: SiteUpdate | null | undefined, now: number = Date.now(),
  time: (iso: string) => string = clockTime): string | null {
  if (!update) {
    return null;
  }
  switch (update.state) {
    case 'scheduled':
      if (update.earlyAccess) {
        return `The server updates${update.serverVersion ? ` to ${update.serverVersion}` : ''} once the running games have ended. No new games start until then.`;
      }
      return new Date(update.at).getTime() <= now
        ? `Updating now; back at about ${time(update.reconnectAt)}.`
        : `Server update ${when(update.at, now, time)} (in ${until(update.at, now)}). Games that would not end before it start afterwards.`;
    case 'updating':
      return `Updating now; back at about ${time(update.reconnectAt)}.`;
    case 'done':
      return `Updated at ${time(update.finishedAt ?? update.at)}.`;
    case 'failed':
      return `The update failed and was undone${update.outcome ? `: ${update.outcome}` : ''}.`;
  }
}

/** The estimate of a time control in milliseconds, as the cutoff counts it: both whole clocks and 60 moves per side. */
export function estimateMs(initialMs: number, incrementMs: number): number {
  return 2 * initialMs + 120 * incrementMs;
}

/** The tournament page's line while an update is scheduled, from its cutoff; null when there is none. */
export function cutoffLine(cutoff: string | null | undefined, update: SiteUpdate | null | undefined,
  now: number = Date.now(), time: (iso: string) => string = clockTime): string | null {
  if (!cutoff || !update || update.state !== 'scheduled') {
    return null;
  }
  if (update.earlyAccess) {
    return 'No new games until the server has updated.';
  }
  return new Date(cutoff).getTime() <= now
    ? `No new games until the update at ${time(update.at)} (cutoff ${time(cutoff)}).`
    : `Server update at ${time(update.at)}: no new game of this tournament starts after ${time(cutoff)}.`;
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
