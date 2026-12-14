import { formatElo, formatError } from './elo';
import type { HistoryPoint, SetupView } from './types';

/** The games a setup needs in the window to be listed; with fewer it is provisional (the server's `LISTED_GAMES`). */
export const LISTED_GAMES = 20;

/** A rating with its interval, `+142 ±38`; provisional ones end in `?`; `—` without a rating (not connected). */
export function ratingText(row: { elo: number | null; eloError: number | null; provisional: boolean }): string {
  if (row.elo == null) {
    return '—';
  }
  const text = row.eloError == null ? formatElo(row.elo) : `${formatElo(row.elo)} ${formatError(row.eloError)}`;
  return row.provisional ? `${text} ?` : text;
}

/** The history as the chart draws it: one label per day, the rating, and the interval's lower and upper edge. */
export function historySeries(history: HistoryPoint[]): { days: string[]; elo: number[]; lower: number[]; upper: number[] } {
  return {
    days: history.map((point) => point.day),
    elo: history.map((point) => point.elo),
    lower: history.map((point) => point.elo - point.error),
    upper: history.map((point) => point.elo + point.error),
  };
}

/** A change of the name a setup played under or of its engine's `id name` (F23), drawn as a point on the history. */
export interface IdNameMark {
  /** The index of the first day in the history on or after the name's first game. */
  index: number;
  idName: string;
}

/**
 * Where the engine's `id name` changed: each name but the first, at the first day of the history on or after its
 * first game; names before the history's first day or after its last are left out.
 */
export function idNameMarks(view: Pick<SetupView, 'history' | 'idNames'>): IdNameMark[] {
  const names = [...view.idNames].sort((a, b) => a.first.localeCompare(b.first));
  const marks: IdNameMark[] = [];
  for (const name of names.slice(1)) {
    const day = name.first.slice(0, 10);
    const index = view.history.findIndex((point) => point.day >= day);
    if (index >= 0) {
      marks.push({ index, idName: name.displayName ?? name.idName ?? 'no id name' });
    }
  }
  return marks;
}

/** Points as the standings show them: `7`, `7½`, `½`. */
export function pointsText(points: number): string {
  const whole = Math.floor(points);
  const half = points - whole >= 0.5;
  return half ? (whole === 0 ? '½' : `${whole}½`) : String(whole);
}

/** A day as `13 Dec 2026`. */
export function dayText(iso: string): string {
  return new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
}
