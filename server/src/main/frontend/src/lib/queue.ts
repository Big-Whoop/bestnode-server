import { t } from './i18n';
import { clockTime } from './pause';
import type { QueueView } from './types';

/** 1st, 2nd, 3rd, 4th, … 11th, 12th, 13th, 21st. */
export function ordinal(n: number): string {
  return t('common.ordinal', { count: n });
}

/** The badge of a queued tournament, such as "Queued (2nd)"; empty when it is not queued (F33). */
export function queueBadge(position: number | null | undefined): string {
  return position && position > 0 ? t('queue.badge', { position: ordinal(position) }) : '';
}

/** The running tournament in words: its name, or "the owner's running tournament" when it is not public. */
function runningName(queue: QueueView): string {
  return queue.running?.name ?? t('queue.ownersRunning');
}

/**
 * What happens to a registering tournament because of its owner's queue, in one sentence; empty when nothing.
 * A tournament that is not queued but could be says that Queue starts it after the running one.
 */
export function queueLine(queue: QueueView | null | undefined): string {
  if (!queue) {
    return '';
  }
  if (queue.position > 0) {
    const before = queue.position - 1;
    const running = runningName(queue);
    return queue.running
      ? before === 0
        ? t('queue.whenEnds', { running })
        : before === 1
          ? t('queue.afterOne', { running })
          : t('queue.afterMany', { running, count: String(before) })
      : t('queue.moment');
  }
  return queue.running ? t('queue.ifQueued', { running: runningName(queue) }) : '';
}

/** Why the start from the queue was refused, in one sentence; empty when it was not (F33). */
export function refusalLine(queue: QueueView | null | undefined, time: (iso: string) => string = clockTime): string {
  const refusal = queue?.refusal;
  return refusal ? t('queue.refused', { time: time(refusal.at), reason: refusal.reason }) : '';
}

/**
 * Which start button a manager of the tournament sees (F33): Queue while its owner runs another and the viewer is no
 * admin (admins run several at once), Leave queue while it is queued, Start otherwise.
 */
export function startAction(queue: QueueView | null | undefined, admin: boolean): 'start' | 'queue' | 'unqueue' {
  if (queue && queue.position > 0) {
    return 'unqueue';
  }
  return queue?.running && !admin ? 'queue' : 'start';
}
