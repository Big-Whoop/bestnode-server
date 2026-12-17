import { locale, t } from './i18n';
import { formatElo, formatError } from './elo';
import type { HistoryPoint, PeriodKind, PeriodView, RankingView, SetupRow, SetupView, WinView } from './types';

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
      marks.push({ index, idName: name.displayName ?? name.idName ?? t('rankings.noIdName') });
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

/** How a listed setup changed in a week: places gained (positive) and Elo won; none for a setup not listed then. */
export interface WeekChange {
  places: number;
  elo: number;
}

/** Each listed setup's change since the ranking a week ago (Peter 2026-12-15). */
export function weekChanges(ranking: Pick<RankingView, 'setups' | 'weekAgo'>): Map<number, WeekChange> {
  const before = new Map((ranking.weekAgo ?? []).map((past, index) => [past.setup, { place: index + 1, elo: past.elo }]));
  const listed = ranking.setups.filter((row) => row.place != null && row.elo != null && !row.provisional);
  const changes = new Map<number, WeekChange>();
  listed.forEach((row, index) => {
    const then = before.get(row.id);
    if (then) {
      changes.set(row.id, { places: then.place - (index + 1), elo: row.elo! - then.elo });
    }
  });
  return changes;
}

/** The setup that won the most Elo in the week, if any won some. */
export function climberOf(ranking: Pick<RankingView, 'setups' | 'weekAgo'>): { row: SetupRow; change: WeekChange } | null {
  const changes = weekChanges(ranking);
  let best: { row: SetupRow; change: WeekChange } | null = null;
  for (const row of ranking.setups) {
    const change = changes.get(row.id);
    if (change && change.elo >= 1 && (!best || change.elo > best.change.elo)) {
      best = { row, change };
    }
  }
  return best;
}

/** The half width of the interval chart's axis: the widest interval's edge, up to the next 100, at least 100. */
export function axisOf(rows: { elo: number | null; eloError: number | null }[]): number {
  const edges = rows.filter((row) => row.elo != null).map((row) => Math.abs(row.elo!) + Math.min(row.eloError ?? 0, 400));
  return Math.max(100, Math.ceil(Math.max(0, ...edges) / 100) * 100);
}

/**
 * A processor's name without what every name carries: `AMD Ryzen 9 7950X 16-Core Processor` as `AMD Ryzen 9 7950X`,
 * `Intel(R) Core(TM) i9-14900K CPU @ 3.20GHz` as `Intel Core i9-14900K` (F46).
 */
export function shortProcessor(processor: string): string {
  return processor
    .replace(/\((R|TM|C)\)/gi, '')
    .replace(/@\s*[\d.]+\s*GHz/gi, '')
    .replace(/\b\d+-Core\b/gi, '')
    .replace(/\b(Processor|CPU)\b/gi, '')
    .replace(/\s+/g, ' ')
    .trim();
}

/** A memory size in MB as `512 MB` or, from 1024 MB on, `1 GB` or `1.5 GB`. */
function sizeText(mb: number): string {
  return mb >= 1024 ? `${Number((mb / 1024).toFixed(1))} GB` : `${mb} MB`;
}

/**
 * What makes a setup, in one line (F46): `Stockfish 17 · 16 threads · 1 GB hash · AMD Ryzen 9 7950X`, leaving out what is
 * unknown; `short` shortens the processor's name.
 */
export function featuresText(
  row: Pick<SetupRow, 'version' | 'threads' | 'hashMb' | 'processor'>,
  short = true,
): string {
  const parts: string[] = [];
  if (row.version) {
    parts.push(row.version);
  }
  if (row.threads != null) {
    parts.push(`${row.threads} ${row.threads === 1 ? 'thread' : 'threads'}`);
  }
  if (row.hashMb != null) {
    parts.push(`${sizeText(row.hashMb)} hash`);
  }
  if (row.processor) {
    parts.push(short ? shortProcessor(row.processor) : row.processor);
  }
  return parts.join(' · ');
}

/** The kinds of periods besides all time, as the page names them (F51). */
export function periodKinds(): [PeriodKind, string][] {
  return (['month', 'season', 'year'] as const).map((kind) => [kind, t(`rankings.kind.${kind}`)]);
}

/**
 * How a period is shown, in the chosen language: `December 2026`, `Winter 2026/27`, `2026`. Built from its key
 * (`2026-12`, `2026-winter`, `2026`), not from the server's English label.
 */
export function periodLabel(period: { kind: PeriodKind; key: string }): string {
  const [year, part] = period.key.split('-');
  if (period.kind === 'month') {
    return new Date(Date.UTC(Number(year), Number(part) - 1, 1)).toLocaleDateString(locale(), { month: 'long', year: 'numeric', timeZone: 'UTC' });
  }
  if (period.kind === 'season') {
    const next = String((Number(year) + 1) % 100).padStart(2, '0');
    return part === 'winter' ? t('rankings.season.winter', { year, next }) : t(`rankings.season.${part as 'spring' | 'summer' | 'autumn'}`, { year });
  }
  return year;
}

/** How long until `to`: `ends in 14 days`, `ends in 5 hours`, `ends in 20 minutes`. */
export function endsInText(to: string, now: Date = new Date()): string {
  const minutes = Math.max(0, Math.round((new Date(to).getTime() - now.getTime()) / 60_000));
  if (minutes >= 48 * 60) {
    return t('rankings.endsInDays', { count: Math.round(minutes / (24 * 60)) });
  }
  if (minutes >= 120) {
    return t('rankings.endsInHours', { count: Math.round(minutes / 60) });
  }
  return t('rankings.endsInMinutes', { count: minutes });
}

/** The heading of a period's ranking: `December 2026 · running · ends in 14 days`, `November 2026 · final`. */
export function periodText(period: PeriodView, now: Date = new Date()): string {
  return period.final
    ? t('rankings.periodFinal', { period: periodLabel(period) })
    : t('rankings.periodRunning', { period: periodLabel(period), ends: endsInText(period.to, now) });
}

/** The line a current period shows while no setup is listed in it yet. */
export function emptyPeriodText(kind: PeriodKind): string {
  return t(`rankings.emptyPeriod.${kind}`, { count: LISTED_GAMES });
}

/** Each setup's wins of finished periods, newest first (F51). */
export function winsBySetup(wins: WinView[] | undefined): Map<number, WinView[]> {
  const bySetup = new Map<number, WinView[]>();
  for (const win of wins ?? []) {
    bySetup.set(win.setup, [...(bySetup.get(win.setup) ?? []), win]);
  }
  return bySetup;
}

/** `Won December 2026, 2026`. */
export function winsTitle(wins: WinView[]): string {
  return t('rankings.won', { periods: wins.map((win) => periodLabel(win)).join(', ') });
}

/** `1st`, `2nd`, `3rd`, `4th`. */
export function ordinal(place: number): string {
  return t('common.ordinal', { count: place });
}
