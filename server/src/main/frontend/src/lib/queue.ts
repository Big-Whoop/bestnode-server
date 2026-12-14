import { clockTime } from './pause';
import type { QueueView } from './types';

/** 1st, 2nd, 3rd, 4th, … 11th, 12th, 13th, 21st. */
export function ordinal(n: number): string {
  const tens = n % 100;
  if (tens >= 11 && tens <= 13) {
    return `${n}th`;
  }
  switch (n % 10) {
    case 1:
      return `${n}st`;
    case 2:
      return `${n}nd`;
    case 3:
      return `${n}rd`;
    default:
      return `${n}th`;
  }
}

/** The badge of a queued tournament, such as "Queued (2nd)"; empty when it is not queued (F33). */
export function queueBadge(position: number | null | undefined): string {
  return position && position > 0 ? `Queued (${ordinal(position)})` : '';
}

/** The running tournament in words: its name, or "the owner's running tournament" when it is not public. */
function runningName(queue: QueueView): string {
  return queue.running?.name ?? "the owner's running tournament";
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
    const others = before === 0 ? '' : before === 1 ? ' and the tournament queued before it' : ` and the ${before} tournaments queued before it`;
    return queue.running
      ? before === 0
        ? `Queued: starts by itself when ${runningName(queue)} ends.`
        : `Queued: starts by itself after ${runningName(queue)}${others}.`
      : `Queued: starts by itself in a moment.`;
  }
  return queue.running ? `Starts by itself when ${runningName(queue)} ends, if you queue it.` : '';
}

/** Why the start from the queue was refused, in one sentence; empty when it was not (F33). */
export function refusalLine(queue: QueueView | null | undefined, time: (iso: string) => string = clockTime): string {
  const refusal = queue?.refusal;
  return refusal ? `Could not start by itself at ${time(refusal.at)}: ${refusal.reason}. Start it or queue it again.` : '';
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
