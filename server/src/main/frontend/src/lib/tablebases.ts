import { locale, t } from './i18n';
import { andList } from './pause';
import type { TablebaseDownload, TablebaseLevel, TournamentSummary } from './types';

const GIB = 1024 ** 3;
const MIB = 1024 ** 2;

/** A size as the card says it: `68.2 GiB`, `378 MiB`, `12 KiB`. */
export function size(bytes: number): string {
  if (bytes >= GIB) {
    return `${(bytes / GIB).toFixed(1)} GiB`;
  }
  return bytes >= MIB ? `${Math.round(bytes / MIB)} MiB` : `${Math.round(bytes / 1024)} KiB`;
}

/** A rate: `18.4 MB/s`, `640 kB/s`. */
export function rate(bytesPerSecond: number): string {
  return bytesPerSecond >= 1e6 ? `${(bytesPerSecond / 1e6).toFixed(1)} MB/s` : `${Math.round(bytesPerSecond / 1e3)} kB/s`;
}

/** How long the rest takes at the rate: `about 25 min left`, nothing when the rate says nothing. */
export function left(bytes: number, bytesPerSecond: number): string | null {
  if (bytesPerSecond <= 0 || bytes <= 0) {
    return null;
  }
  const seconds = bytes / bytesPerSecond;
  if (seconds < 60) {
    return t('tablebases.left.underMinute');
  }
  const minutes = Math.round(seconds / 60);
  if (minutes < 90) {
    return t('tablebases.left.minutes', { minutes });
  }
  const hours = new Intl.NumberFormat(locale(), { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(Number((minutes / 60).toFixed(1)));
  return t('tablebases.left.hours', { hours });
}

/** The levels a target takes: all up to it. */
export const levelsOf = (view: TablebaseDownload, target: number): TablebaseLevel[] =>
  view.levels.filter((level) => level.level <= target);

const sum = (levels: TablebaseLevel[], of: (level: TablebaseLevel) => number) => levels.reduce((total, level) => total + of(level), 0);

/** What a target is called with its size: `3 to 6 pieces (68.2 GiB)`. */
export function targetLabel(view: TablebaseDownload, target: number): string {
  if (target === 0) {
    return t('tablebases.target.none');
  }
  return t('tablebases.target.label', { target: String(target), size: size(sum(levelsOf(view, target), (level) => level.bytes)) });
}

/** The bytes a target still has to download. */
export const toDownload = (view: TablebaseDownload, target: number): number =>
  sum(levelsOf(view, target), (level) => level.bytes - level.presentBytes);

/** Why a target does not fit on the disk, if it does not: what it needs, what must stay free, what is free. */
export function shortage(view: TablebaseDownload, target: number): string | null {
  const needs = toDownload(view, target);
  if (needs === 0 || view.freeBytes == null || needs + view.minFreeBytes <= view.freeBytes) {
    return null;
  }
  return t('tablebases.shortage', { needs: size(needs), minFree: size(view.minFreeBytes), free: size(view.freeBytes) });
}

/** The state line: what the server has. */
export function stateLine(view: TablebaseDownload): string {
  if (view.available === 0) {
    return t('tablebases.state.none');
  }
  const levels = view.levels.filter((level) => level.active);
  if (levels.length === 0) {
    // fewer than the 3 to 5 pieces of the first level: tables of the server's own directories
    return t('tablebases.state.upTo', { pieces: view.available });
  }
  const files = sum(levels, (level) => level.present);
  const downloaded = sum(levels, (level) => level.downloaded);
  const where =
    downloaded === files
      ? t('tablebases.where.downloaded')
      : downloaded === 0
        ? t('tablebases.where.own')
        : t('tablebases.where.mixed', { downloaded, own: files - downloaded });
  return t('tablebases.state.files', { pieces: view.available, files, size: size(sum(levels, (level) => level.presentBytes)), where });
}

/** The bytes of the target that are there, the file under way included, and the bytes it has in all. */
export function progress(view: TablebaseDownload): { done: number; total: number } {
  const levels = levelsOf(view, view.target);
  const under = view.current && !view.current.checking ? view.current.received : 0;
  const total = sum(levels, (level) => level.bytes);
  return { done: Math.min(sum(levels, (level) => level.presentBytes) + under, total), total };
}

/** The line under the bar: the level under way, its files and bytes, the rate and the time left. */
export function progressLine(view: TablebaseDownload): string {
  const level = levelsOf(view, view.target).find((candidate) => candidate.present < candidate.files);
  if (!level) {
    return t('tablebases.finishing');
  }
  const under = view.current && !view.current.checking ? view.current.received : 0;
  const received = level.presentBytes + under;
  const parts = [
    t('tablebases.progress.files', {
      level: level.level === 5 ? t('tablebases.level.5') : t('tablebases.level.6'),
      present: level.present,
      files: level.files,
    }),
    t('tablebases.progress.bytes', { received: size(received), total: size(level.bytes) }),
  ];
  if (view.state === 'downloading' && view.rate > 0) {
    parts.push(rate(view.rate));
    const rest = left(toDownload(view, view.target) - under, view.rate);
    if (rest) {
      parts.push(rest);
    }
  }
  return parts.join(', ');
}

/**
 * The tournaments that still play and asked for more pieces than a lower target leaves: they play on, and positions
 * above what is left are played out (F16's warning).
 */
export function affected(tournaments: TournamentSummary[], remaining: number): string[] {
  return tournaments
    .filter((tournament) => tournament.status !== 'finished' && tournament.status !== 'cancelled')
    .filter((tournament) => (tournament.settings.adjudication?.tablebase?.maxPieces ?? 0) > remaining)
    .map((tournament) => tournament.settings.name);
}

/** The pieces that are left when the downloaded tables above a target go: what the server's own directories hold. */
export function remainingPieces(view: TablebaseDownload, target: number): number {
  let pieces = 0;
  for (const level of view.levels) {
    const kept = level.level <= target ? level.present : level.present - level.downloaded;
    if (kept < level.files || !level.active) {
      break;
    }
    pieces = level.level;
  }
  return Math.min(pieces, view.available);
}

/** What the confirmation of a removal says. */
export function removalQuestion(view: TablebaseDownload, target: number, tournaments: TournamentSummary[]): string {
  const going = view.levels.filter((level) => level.level > target);
  const files = sum(going, (level) => level.downloaded);
  const bytes = sum(going, (level) => level.downloadedBytes);
  const names = affected(tournaments, remainingPieces(view, target));
  const what =
    target === 0
      ? t('tablebases.remove.all')
      : t('tablebases.remove.levels', { levels: andList(going.map((level) => (level.level === 5 ? '3–5' : String(level.level)))) });
  const question = t('tablebases.remove.question', { what, files, size: size(bytes) });
  return names.length > 0 ? `${question} ${t('tablebases.remove.affected', { names: names.join(', ') })}` : question;
}
