import { describe, expect, it } from 'vitest';
import { dayText, historySeries, idNameMarks, pointsText, ratingText } from './rankings';

describe('rankings', () => {
  it('shows a rating with its interval, provisional ones with ?, none as —', () => {
    expect(ratingText({ elo: 142.4, eloError: 38.2, provisional: false })).toBe('+142 ±38');
    expect(ratingText({ elo: -12, eloError: 90, provisional: true })).toBe('−12 ±90 ?');
    expect(ratingText({ elo: null, eloError: null, provisional: true })).toBe('—');
  });

  it('draws the interval around the rating', () => {
    expect(historySeries([{ day: '2026-12-01', elo: 10, error: 30, games: 20 }])).toEqual({
      days: ['2026-12-01'],
      elo: [10],
      lower: [-20],
      upper: [40],
    });
  });

  it('marks each new id name at its first day in the history', () => {
    const history = ['2026-12-01', '2026-12-03', '2026-12-05'].map((day) => ({ day, elo: 0, error: 10, games: 20 }));
    const idNames = [
      { idName: 'Stockfish 18', first: '2026-12-04T10:00:00Z', last: '2026-12-05T10:00:00Z', games: 4 },
      { idName: 'Stockfish 17.1', first: '2026-11-20T10:00:00Z', last: '2026-12-03T10:00:00Z', games: 30 },
      { idName: 'Stockfish dev', first: '2026-12-06T10:00:00Z', last: '2026-12-06T11:00:00Z', games: 1 },
    ];
    expect(idNameMarks({ history, idNames })).toEqual([{ index: 2, idName: 'Stockfish 18' }]);
    expect(idNameMarks({ history, idNames: idNames.slice(1, 2) })).toEqual([]);
  });

  it('writes points and days', () => {
    expect(pointsText(7)).toBe('7');
    expect(pointsText(7.5)).toBe('7½');
    expect(pointsText(0.5)).toBe('½');
    expect(dayText('2026-12-13')).toBe('13 Dec 2026');
  });
});
