import { describe, expect, it } from 'vitest';
import { comparable, eloOf, formatElo, formatError, formatPercent, headToHead, matchOf, phi } from './elo';
import type { Outcome, Pairing, PairingStatus, TournamentView } from './types';

let round = 0;

function game(white: string, black: string, outcome: Outcome | null, status: PairingStatus = 'played', at?: [number, number]): Pairing {
  const [r, g] = at ?? [++round, 1];
  return { round: r, board: 1, game: g, white, black, status, outcome };
}

/** `count` unpaired games of a against b with the given outcome for a. */
function games(count: number, result: 'win' | 'draw' | 'loss'): Pairing[] {
  const outcome: Outcome = result === 'win' ? '1-0' : result === 'loss' ? '0-1' : '1/2-1/2';
  return Array.from({ length: count }, () => game('a', 'b', outcome));
}

/** A pair: a with white in game 1, b with white in game 2; a's halves in each. */
function pair(first: number, second: number): Pairing[] {
  const r = ++round;
  const outcome = (halves: number, aWhite: boolean): Outcome => {
    const white = aWhite ? halves : 2 - halves;
    return white === 2 ? '1-0' : white === 0 ? '0-1' : '1/2-1/2';
  };
  return [game('a', 'b', outcome(first, true), 'played', [r, 1]), game('b', 'a', outcome(second, false), 'played', [r, 2])];
}

/** Complete pairs with the pentanomial counts given. */
function pentanomial(counts: number[]): Pairing[] {
  const splits = [
    [0, 0],
    [0, 1],
    [1, 1],
    [1, 2],
    [2, 2],
  ];
  return counts.flatMap((count, k) => Array.from({ length: count }, () => pair(splits[k][0], splits[k][1])).flat());
}

describe('head-to-head as fastchess prints it', () => {
  it('reproduces the trinomial example: W 30, D 50, L 20', () => {
    const result = headToHead([...games(30, 'win'), ...games(50, 'draw'), ...games(20, 'loss')], 'a', 'b')!;
    expect(result.model).toBe('trinomial');
    expect([result.wins, result.draws, result.losses, result.games]).toEqual([30, 50, 20, 100]);
    expect(result.score).toBeCloseTo(0.55, 10);
    expect(result.drawRatio).toBeCloseTo(0.5, 10);
    expect(result.elo.toFixed(1)).toBe('34.9');
    expect(result.error.toFixed(1)).toBe('48.5');
    expect(((result.los ?? 0) * 100).toFixed(1)).toBe('92.1');
  });

  it('reproduces the pentanomial example: [2, 10, 25, 9, 4]', () => {
    const result = headToHead(pentanomial([2, 10, 25, 9, 4]), 'a', 'b')!;
    expect(result.model).toBe('pentanomial');
    expect(result.pairs).toEqual([2, 10, 25, 9, 4]);
    expect(result.games).toBe(100);
    expect(result.elo.toFixed(1)).toBe('10.4');
    expect(result.error.toFixed(1)).toBe('44.8');
    expect(((result.los ?? 0) * 100).toFixed(1)).toBe('67.7');
  });

  it('is the same from the other side, mirrored', () => {
    const all = [...games(30, 'win'), ...games(50, 'draw'), ...games(20, 'loss')];
    const other = headToHead(all, 'b', 'a')!;
    expect(other.elo.toFixed(1)).toBe('-34.9');
    expect([other.wins, other.losses]).toEqual([20, 30]);
  });

  it('leaves out one game waiting for its pair, and names it', () => {
    const r = ++round;
    const all = [...pentanomial([1, 2, 3, 2, 1]), game('a', 'b', '1-0', 'played', [r, 1]), game('b', 'a', null, 'pending', [r, 2])];
    const result = headToHead(all, 'a', 'b')!;
    expect(result.model).toBe('pentanomial');
    expect(result.waiting).toBe(true);
    expect(result.pairs).toEqual([1, 2, 3, 2, 1]);
    expect(result.games).toBe(18);
    expect(result.score).toBeCloseTo(0.5, 10);
    expect(result.elo).toBeCloseTo(0, 10);
  });

  it('falls back to trinomial when a game is outside a pair', () => {
    const r = ++round;
    const all = [...pentanomial([1, 2, 3, 2, 1]), game('a', 'b', '1-0', 'played', [r, 1]), game('b', 'a', '1-0', 'forfeit', [r, 2])];
    expect(headToHead(all, 'a', 'b')!.model).toBe('trinomial');
  });

  it('handles scores of 0 and 1, no decisive games and no spread', () => {
    const allWins = headToHead(games(3, 'win'), 'a', 'b')!;
    expect(allWins.elo).toBe(Infinity);
    expect(allWins.error).toBe(Infinity);
    expect(allWins.los).toBeCloseTo(phi(3 / Math.sqrt(3)), 6);
    const allDraws = headToHead(games(4, 'draw'), 'a', 'b')!;
    expect(allDraws.elo).toBe(0);
    expect(allDraws.error).toBe(Infinity);
    expect(allDraws.los).toBeNull();
    const splitPairs = headToHead(pentanomial([0, 0, 5, 0, 0]), 'a', 'b')!;
    expect(splitPairs.los).toBeNull();
    expect(splitPairs.error).toBe(Infinity);
  });

  it('counts one pair as two games, trinomially: one pair has no spread', () => {
    const one = headToHead(pentanomial([0, 0, 0, 1, 0]), 'a', 'b')!;
    expect(one.model).toBe('trinomial');
    expect([one.wins, one.draws, one.losses]).toEqual([1, 1, 0]);
    expect(one.elo.toFixed(1)).toBe('190.8');
    expect(one.error).toBe(Infinity);
  });

  it('ignores forfeits, byes, aborted and other entries’ games', () => {
    const all = [game('a', 'b', '1-0', 'forfeit'), game('a', 'b', null, 'aborted'), game('a', 'c', '1-0'), game('a', 'b', '0-1')];
    const result = headToHead(all, 'a', 'b')!;
    expect([result.wins, result.losses, result.games]).toEqual([0, 1, 1]);
    expect(headToHead([game('a', 'c', '1-0')], 'a', 'b')).toBeNull();
  });
});

describe('formatting', () => {
  it('signs Elo, marks infinity and rounds', () => {
    expect(formatElo(63.4)).toBe('+63');
    expect(formatElo(-30.2)).toBe('−30');
    expect(formatElo(0.2)).toBe('0');
    expect(formatElo(34.86, 1)).toBe('+34.9');
    expect(formatElo(-Infinity)).toBe('−∞');
    expect(formatError(41.2)).toBe('±41');
    expect(formatError(Infinity)).toBe('±∞');
    expect(formatPercent(0.9213, 1)).toBe('92.1 %');
    expect(formatPercent(null)).toBe('—');
    expect(eloOf(0.5)).toBe(0);
  });
});

describe('the summary line', () => {
  it('counts the colours and the draw ratio', async () => {
    const { summaryText } = await import('@/components/HeadToHead');
    expect(summaryText({ games: 30, whiteWins: 9, draws: 17, blackWins: 4 })).toBe('30 games: White 9, draws 17, Black 4 (57 % draws)');
    expect(summaryText({ games: 0, whiteWins: 0, draws: 0, blackWins: 0 })).toBeNull();
    expect(summaryText(null)).toBeNull();
  });
});

describe('what is compared', () => {
  const view = (entrants: string[], standings: string[], games: Pairing[]) =>
    ({
      entries: entrants.map((id, i) => ({ id, client: 'u/c', number: i + 1, status: 'active', connected: true })),
      standings: { standings: standings.map((entrant, i) => ({ entrant, place: i + 1 })), crosstable: [] },
      games,
    }) as unknown as TournamentView;

  it('lists entrants in standings order, or in entry order before the standings', () => {
    expect(comparable(view(['a', 'b', 'c'], ['c', 'a', 'b'], []))).toEqual(['c', 'a', 'b']);
    expect(comparable(view(['a', 'b', 'c'], [], []))).toEqual(['a', 'b', 'c']);
  });

  it('is a match only with exactly two entries and a counted game', () => {
    expect(matchOf(view(['a', 'b'], ['b', 'a'], [game('a', 'b', '0-1')]))).toEqual(['b', 'a']);
    expect(matchOf(view(['a', 'b'], ['a', 'b'], [game('a', 'b', null, 'pending')]))).toBeNull();
    expect(matchOf(view(['a', 'b', 'c'], ['a', 'b', 'c'], [game('a', 'b', '1-0')]))).toBeNull();
  });
});
