import { describe, expect, it } from 'vitest';
import {
  axisOf,
  climberOf,
  dayText,
  emptyPeriodText,
  endsInText,
  featuresText,
  historySeries,
  idNameMarks,
  ordinal,
  periodText,
  pointsText,
  ratingText,
  shortProcessor,
  weekChanges,
  winsBySetup,
  winsTitle,
} from './rankings';
import type { SetupRow } from './types';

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

  it('counts the places gained and the Elo won in a week, and finds the climber', () => {
    const row = (id: number, elo: number, place: number, provisional = false) => ({ id, elo, place, provisional, eloError: 20 }) as SetupRow;
    const ranking = {
      setups: [row(1, 100, 1), row(2, 60, 2), row(3, 10, 3), row(4, 5, 4), row(5, 0, 5, true)],
      weekAgo: [
        { day: '2026-12-08', setup: 2, elo: 80 },
        { day: '2026-12-08', setup: 3, elo: -20 },
        { day: '2026-12-08', setup: 1, elo: -30 },
        { day: '2026-12-08', setup: 9, elo: -40 },
      ],
    };
    expect(Object.fromEntries(weekChanges(ranking))).toEqual({ 1: { places: 2, elo: 130 }, 2: { places: -1, elo: -20 }, 3: { places: -1, elo: 30 } });
    expect(climberOf(ranking)?.row.id).toBe(1);
    expect(climberOf({ setups: ranking.setups, weekAgo: [] })).toBeNull();
  });

  it('writes what makes a setup in one line (F46)', () => {
    expect(featuresText({ version: 'Stockfish 17', threads: 16, hashMb: 1024, processor: 'AMD Ryzen 9 7950X 16-Core Processor' })).toBe(
      'Stockfish 17 · 16 threads · 1 GB hash · AMD Ryzen 9 7950X',
    );
    expect(featuresText({ version: 'SF', threads: 1, hashMb: 1536, processor: 'AMD Ryzen 9 7950X 16-Core Processor' }, false)).toBe(
      'SF · 1 thread · 1.5 GB hash · AMD Ryzen 9 7950X 16-Core Processor',
    );
    expect(featuresText({ version: 'Integral v8', threads: null, hashMb: 256, processor: null })).toBe('Integral v8 · 256 MB hash');
    expect(shortProcessor('Intel(R) Core(TM) i9-14900K CPU @ 3.20GHz')).toBe('Intel Core i9-14900K');
    expect(shortProcessor('Apple M3 Max')).toBe('Apple M3 Max');
  });

  it('scales the interval chart to the widest interval', () => {
    expect(axisOf([{ elo: 142, eloError: 18 }, { elo: -60, eloError: 70 }])).toBe(200);
    expect(axisOf([{ elo: 10, eloError: 5 }, { elo: null, eloError: null }])).toBe(100);
  });

  it('heads a period with its label and whether it runs or is final (F51)', () => {
    const now = new Date('2026-12-17T12:00:00Z');
    const december = { kind: 'month', key: '2026-12', label: 'December 2026', from: '2026-12-01T00:00:00Z', to: '2027-01-01T00:00:00Z', previous: '2026-11', next: null } as const;
    expect(periodText({ ...december, final: false }, now)).toBe('December 2026 · running · ends in 15 days');
    expect(periodText({ ...december, final: true }, now)).toBe('December 2026 · final');
    expect(endsInText('2026-12-17T17:00:00Z', now)).toBe('ends in 5 hours');
    expect(endsInText('2026-12-17T12:01:00Z', now)).toBe('ends in 1 minute');
    expect(emptyPeriodText('month')).toBe('No setup has 20 games this month yet.');
  });

  it('groups period wins by setup and names them (F51)', () => {
    const wins = winsBySetup([
      { setup: 7, kind: 'month', key: '2026-12', label: 'December 2026' },
      { setup: 8, kind: 'month', key: '2026-11', label: 'November 2026' },
      { setup: 7, kind: 'year', key: '2026', label: '2026' },
    ]);
    expect(wins.get(7)?.length).toBe(2);
    expect(winsTitle(wins.get(7)!)).toBe('Won December 2026, 2026');
    expect(winsBySetup(undefined).size).toBe(0);
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 101].map(ordinal)).toEqual(['1st', '2nd', '3rd', '4th', '11th', '12th', '13th', '21st', '22nd', '101st']);
  });
});
