import { t } from './i18n';
import { ownerLine, partsOf, shownNameOf } from '@/lib/names';
import type { GameListEntry, GameResult, TournamentStatus, TournamentSummary, TournamentView } from '@/lib/types';

/** Running tournaments first, then the ones open for entries, then the finished ones, the latest first; no cancelled. */
export function feedOf(tournaments: TournamentSummary[], limit: number): TournamentSummary[] {
  const order: Record<TournamentStatus, number> = { running: 0, registering: 1, finished: 2, cancelled: 3 };
  const latest = (t: TournamentSummary) => Date.parse(t.endedAt ?? t.startedAt ?? t.createdAt);
  return tournaments
    .filter((t) => t.status !== 'cancelled')
    .sort((a, b) => order[a.status] - order[b.status] || latest(b) - latest(a))
    .slice(0, limit);
}

export interface Leader {
  name: string;
  owner: string;
  points: number;
}

/**
 * Who leads a tournament, or won it: the most points, the first in the standings' order on a tie (a gauntlet lists
 * its challengers first, so the field's best counts too); null before any game counted.
 */
export function leaderOf(view: TournamentView): Leader | null {
  const standings = view.standings.standings;
  if (standings.every((standing) => standing.played === 0)) {
    return null;
  }
  const first = standings.reduce((best, standing) => (standing.points > best.points ? standing : best));
  const entry = view.entries.find((candidate) => candidate.id === first.entrant);
  return {
    name: entry ? shownNameOf({ id: entry.id, displayName: entry.displayName, engineIdName: entry.engineIdName }) : partsOf(first.entrant).engine,
    owner: ownerLine(entry?.client ?? partsOf(first.entrant).client),
    points: first.points,
  };
}

/** The latest decided games, newest first: interrupted games and games without a result are left out. */
export function latestResults(finished: GameListEntry[], limit: number): GameListEntry[] {
  return finished
    .filter((game) => game.end?.result && !game.end.interrupted)
    .sort((a, b) => Date.parse(b.end!.endedAt) - Date.parse(a.end!.endedAt))
    .slice(0, limit);
}

/** Winner first: `[winner, loser, drawn]` by colour; a draw keeps White first. */
export function sidesOf(result: GameResult): ['white' | 'black', 'white' | 'black', boolean] {
  return result === '0-1' ? ['black', 'white', false] : ['white', 'black', result === '1/2-1/2'];
}

/** `just now`, `5 min ago`, `3 h ago`, `2 d ago`. */
export function ago(iso: string, now: number): string {
  const minutes = Math.max(0, Math.floor((now - Date.parse(iso)) / 60_000));
  if (minutes < 1) {
    return t('ago.now');
  }
  if (minutes < 60) {
    return t('ago.minutes', { minutes });
  }
  const hours = Math.floor(minutes / 60);
  return hours < 24 ? t('ago.hours', { hours }) : t('ago.days', { days: Math.floor(hours / 24) });
}

/** The largest running tournament: the most entries, then the most games. */
export function largestRunning(tournaments: TournamentSummary[]): TournamentSummary | null {
  return (
    tournaments
      .filter((t) => t.status === 'running')
      .sort((a, b) => b.entries - a.entries || b.games - a.games)[0] ?? null
  );
}
