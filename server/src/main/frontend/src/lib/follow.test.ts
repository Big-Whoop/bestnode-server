import { describe, expect, it } from 'vitest';
import { type Follow, hasGames, keyOf, step, targetOf } from './follow';
import type { Pairing, PairingStatus, TournamentView } from './types';

const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

function game(board: number, white: string, black: string, status: PairingStatus, gameId: string | null = null): Pairing {
  return { round: 1, board, game: 1, white, black, startFen: START, status, gameId };
}

function tournament(games: Pairing[], status: TournamentView['status'] = 'running'): TournamentView {
  return {
    id: 't1',
    version: 1,
    settings: {
      name: 'Cup',
      format: 'round-robin',
      initialMs: 60_000,
      incrementMs: 1_000,
      multiPv: 1,
      ponder: false,
      visibility: 'public',
      slots: [],
      openSlots: 0,
      startFens: [],
    },
    requests: [],
    status,
    createdAt: '2026-12-13T00:00:00Z',
    entries: [],
    games,
    standings: { standings: [], crosstable: [] },
  };
}

const follow = (target: Follow['target'], from: string | null = 'g1', seen: string[] | null = null): Follow => ({ target, from, seen });

describe('follow', () => {
  it('round-trips the dropdown values', () => {
    for (const target of [{ kind: 'next' }, { kind: 'any' }, { kind: 'engine', entrant: 'c/sf' }] as const) {
      expect(targetOf(keyOf(target))).toEqual(target);
    }
    expect(targetOf('')).toBeNull();
    expect(targetOf('engine:')).toBeNull();
  });

  it('greys out targets without a game left', () => {
    const view = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'played', 'g0')]);
    expect(hasGames(view, 'g1', { kind: 'next' })).toBe(false);
    expect(hasGames(view, 'g1', { kind: 'any' })).toBe(true);
    expect(hasGames(view, 'g1', { kind: 'engine', entrant: 'c' })).toBe(true);
    expect(hasGames(view, 'g1', { kind: 'engine', entrant: 'b' })).toBe(false);
    const later = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'b', 'c', 'pending')]);
    expect(hasGames(later, 'g1', { kind: 'next' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'any' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'engine', entrant: 'b' })).toBe(true);
    expect(hasGames(later, 'g1', { kind: 'engine', entrant: 'a' })).toBe(false);
  });

  it('waits while the game on screen is played', () => {
    const view = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }))).toEqual({ action: 'wait', follow: follow({ kind: 'any' }, 'g1', ['g2']) });
  });

  it('goes to any other game being played once the game on screen has ended', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }, 'g1', []))).toEqual({ action: 'go', gameId: 'g2' });
  });

  it('takes for "next" only a game that starts after the game on screen has ended', () => {
    const ended = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'pending')]);
    const first = step(ended, 'g1', follow({ kind: 'next' }, 'g1', ['g2']));
    expect(first).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g1', ['g2']) });
    const started = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'a', 'c', 'playing', 'g3')]);
    expect(step(started, 'g1', first.action === 'wait' ? first.follow : follow({ kind: 'next' }))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('takes for "next" a game that started with the same update that ended the game on screen', () => {
    const playing = tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'a', 'pending')]);
    const before = step(playing, 'g1', follow({ kind: 'next' }));
    expect(before).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g1', ['g2']) });
    const both = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'a', 'playing', 'g3')]);
    expect(step(both, 'g1', before.action === 'wait' ? before.follow : follow({ kind: 'next' }))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('follows an engine into its game being played, or waits for it', () => {
    const away = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'e', 'pending')]);
    expect(step(away, 'g1', follow({ kind: 'engine', entrant: 'b' }, 'g1', ['g2']))).toMatchObject({ action: 'wait' });
    expect(step(away, 'g1', follow({ kind: 'engine', entrant: 'd' }, 'g1', ['g2']))).toEqual({ action: 'go', gameId: 'g2' });
    const started = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'b', 'e', 'playing', 'g3')]);
    expect(step(started, 'g1', follow({ kind: 'engine', entrant: 'b' }, 'g1', ['g2']))).toEqual({ action: 'go', gameId: 'g3' });
  });

  it('does not move a page opened on a game that has already ended', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g1', follow({ kind: 'any' }, 'g2', ['x']))).toEqual({ action: 'wait', follow: follow({ kind: 'any' }, 'g1') });
  });

  it('stops once the target has no game left after the game on screen', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2'), game(3, 'c', 'd', 'pending')]);
    expect(step(view, 'g1', follow({ kind: 'engine', entrant: 'a' }, 'g1', ['g2']))).toEqual({ action: 'stop' });
    expect(step(view, 'g1', follow({ kind: 'next' }, 'g1', ['g2']))).toMatchObject({ action: 'wait' });
  });

  it('does not take the replacement of an interrupted game as the next one', () => {
    const resumed: Pairing = { ...game(2, 'c', 'd', 'playing', 'g3'), resume: { fen: START, whiteMs: 1, blackMs: 1, ready: true } };
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), resumed, game(3, 'a', 'c', 'pending')]);
    expect(hasGames(tournament([game(1, 'a', 'b', 'playing', 'g1'), game(2, 'c', 'd', 'interrupted', 'g2')]), 'g1', { kind: 'next' })).toBe(false);
    expect(step(view, 'g1', follow({ kind: 'next' }, 'g1', []))).toMatchObject({ action: 'wait' });
  });

  it('starts over on a new game page and stops with the tournament', () => {
    const view = tournament([game(1, 'a', 'b', 'played', 'g1'), game(2, 'c', 'd', 'playing', 'g2')]);
    expect(step(view, 'g2', follow({ kind: 'next' }, 'g1', ['x']))).toEqual({ action: 'wait', follow: follow({ kind: 'next' }, 'g2', []) });
    expect(step(tournament(view.games, 'finished'), 'g1', follow({ kind: 'any' }))).toEqual({ action: 'stop' });
  });
});
