import { describe, expect, it } from 'vitest';
import { ago, feedOf, largestRunning, latestResults, leaderOf, sidesOf } from './landing';
import type { GameListEntry, TournamentStatus, TournamentSummary, TournamentView } from './types';

const tournament = (id: string, status: TournamentStatus, at: string): TournamentSummary =>
  ({ id, status, createdAt: at, startedAt: at, endedAt: status === 'finished' ? at : null }) as TournamentSummary;

const game = (id: string, result: '1-0' | '0-1' | '1/2-1/2' | null, endedAt: string, interrupted = false): GameListEntry =>
  ({ header: { id }, status: 'finished', moves: 40, end: { result, termination: 'normal', endedAt, interrupted } }) as GameListEntry;

describe('the landing page', () => {
  it('shows running tournaments first, then open ones, then the latest finished; never cancelled ones', () => {
    const feed = feedOf(
      [
        tournament('old', 'finished', '2026-12-01T00:00:00Z'),
        tournament('gone', 'cancelled', '2026-12-14T00:00:00Z'),
        tournament('open', 'registering', '2026-12-10T00:00:00Z'),
        tournament('new', 'finished', '2026-12-13T00:00:00Z'),
        tournament('live', 'running', '2026-12-12T00:00:00Z'),
      ],
      4,
    );
    expect(feed.map((t) => t.id)).toEqual(['live', 'open', 'new', 'old']);
    expect(feedOf([tournament('a', 'running', '2026-12-12T00:00:00Z')], 0)).toEqual([]);
  });

  it('names the leader by its shown name, and nobody before a game counted', () => {
    const view = {
      entries: [{ id: 'peter/ryzen/sf', client: 'peter/ryzen', engineIdName: 'Stockfish 17', displayName: 'Fish' }],
      standings: { standings: [{ entrant: 'peter/ryzen/sf', points: 2.5, played: 3 }] },
    } as unknown as TournamentView;
    expect(leaderOf(view)).toEqual({ name: 'Fish', owner: 'peter · ryzen', points: 2.5 });
    const before = { ...view, standings: { standings: [{ entrant: 'peter/ryzen/sf', points: 0, played: 0 }] } } as unknown as TournamentView;
    expect(leaderOf(before)).toBeNull();
    const gauntlet = {
      ...view,
      standings: { standings: [{ entrant: 'c/x/a', points: 1, played: 2 }, { entrant: 'peter/ryzen/sf', points: 1.5, played: 2 }] },
    } as unknown as TournamentView;
    expect(leaderOf(gauntlet)?.name).toBe('Fish');
  });

  it('lists the latest decided games, newest first, without interrupted ones', () => {
    const games = [
      game('a', '1-0', '2026-12-14T10:00:00Z'),
      game('b', '1/2-1/2', '2026-12-14T12:00:00Z'),
      game('c', '0-1', '2026-12-14T13:00:00Z', true),
      game('d', null, '2026-12-14T14:00:00Z'),
      game('e', '0-1', '2026-12-14T11:00:00Z'),
    ];
    expect(latestResults(games, 2).map((g) => g.header.id)).toEqual(['b', 'e']);
  });

  it('puts the winner first', () => {
    expect(sidesOf('1-0')).toEqual(['white', 'black', false]);
    expect(sidesOf('0-1')).toEqual(['black', 'white', false]);
    expect(sidesOf('1/2-1/2')).toEqual(['white', 'black', true]);
  });

  it('features the running tournament with the most entries, then the most games', () => {
    const t = (id: string, status: TournamentStatus, entries: number, games: number) => ({ ...tournament(id, status, '2026-12-14T00:00:00Z'), entries, games });
    expect(largestRunning([t('small', 'running', 4, 12), t('open', 'registering', 40, 0), t('big', 'running', 10, 45), t('long', 'running', 10, 90)])?.id).toBe('long');
    expect(largestRunning([t('done', 'finished', 30, 400)])).toBeNull();
  });

  it('says how long ago', () => {
    const now = Date.parse('2026-12-14T12:00:00Z');
    expect(ago('2026-12-14T11:59:30Z', now)).toBe('just now');
    expect(ago('2026-12-14T11:55:00Z', now)).toBe('5 min ago');
    expect(ago('2026-12-14T09:00:00Z', now)).toBe('3 h ago');
    expect(ago('2026-12-12T11:00:00Z', now)).toBe('2 d ago');
  });
});
