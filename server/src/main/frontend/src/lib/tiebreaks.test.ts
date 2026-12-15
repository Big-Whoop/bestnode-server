import { describe, expect, it } from 'vitest';
import { decidingTiebreaks, defaultTiebreaks, formatTiebreak, tiebreakLabels, TIEBREAKS } from './tiebreaks';
import type { Standing, StandingsColumn } from './types';

const columns: StandingsColumn[] = [
  { key: 'buchholz-cut-1', label: 'BH-C1', name: 'Buchholz cut 1' },
  { key: 'direct-encounter', label: 'DE', name: 'Direct encounter' },
  { key: 'wins', label: 'W', name: 'Wins' },
];

function row(entrant: string, place: number, points: number, tiebreaks: (number | null)[], shared = false): Standing {
  return { place, shared, entrant, points, sonnebornBerger: 0, wins: 0, played: 4, withdrawn: false, tiebreaks };
}

describe('formatTiebreak', () => {
  it('writes halves as ½, quarters with two decimals and nothing for a missing value', () => {
    expect(formatTiebreak(3)).toBe('3');
    expect(formatTiebreak(2.5)).toBe('2½');
    expect(formatTiebreak(0.5)).toBe('½');
    expect(formatTiebreak(2.75)).toBe('2.75');
    expect(formatTiebreak(null)).toBe('');
    expect(formatTiebreak(undefined)).toBe('');
  });
});

describe('decidingTiebreaks', () => {
  it('names the first tiebreak that separates a row from the one above with equal points', () => {
    const standings = [
      row('a', 1, 3, [7, null, 2]),
      row('b', 2, 3, [6, null, 3]),
      row('c', 3, 3, [6, null, 1]),
      row('d', 4, 2, [9, null, 2]),
    ];
    expect(decidingTiebreaks(standings, columns)).toEqual([-1, 0, 2, -1]);
  });

  it('names none for a shared place or another gauntlet table', () => {
    const shared = [row('a', 1, 3, [7, 1, 2], true), row('b', 1, 3, [7, 1, 2], true)];
    expect(decidingTiebreaks(shared, columns)).toEqual([-1, -1]);
    const tables = [{ ...row('a', 1, 2, [1, null, 1]), group: 'challenger' as const }, { ...row('b', 1, 2, [0, null, 0]), group: 'field' as const }];
    expect(decidingTiebreaks(tables, columns)).toEqual([-1, -1]);
  });
});

describe('the tiebreaks to choose (F38)', () => {
  it('names them in short and gives each format its default', () => {
    expect(tiebreakLabels(defaultTiebreaks('round-robin'))).toBe('SB, DE, W');
    expect(tiebreakLabels(defaultTiebreaks('gauntlet'))).toBe('SB, W');
    expect(tiebreakLabels([])).toBe('points only');
    expect(TIEBREAKS).toHaveLength(10);
  });
});
