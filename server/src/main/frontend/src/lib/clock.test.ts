import { describe, expect, it } from 'vitest';
import { clockMoves, formatClock, formatDuration, formatTimeControl, headerShortForm, movesToControl, oddsBadge, remaining, settingsShortForm, shortForm, timePerSide, toControlText } from './clock';

describe('clock', () => {
  const clocks = { whiteMs: 60_000, blackMs: 50_000, running: 'white' as const };

  it('counts the running side down from the moment the clocks arrived', () => {
    expect(remaining(clocks, 'white', 1_000, 3_500)).toBe(57_500);
    expect(remaining(clocks, 'black', 1_000, 3_500)).toBe(50_000);
    expect(remaining(clocks, 'white', 1_000, 100_000)).toBe(0);
    expect(remaining({ ...clocks, running: null }, 'white', 1_000, 3_500)).toBe(60_000);
  });

  it('shows tenths in the last ten seconds', () => {
    expect(formatClock(3_723_456)).toBe('01:02:03');
    expect(formatClock(65_000)).toBe('01:05');
    expect(formatClock(10_000)).toBe('00:10');
    expect(formatClock(9_480)).toBe('00:09.4');
    expect(formatClock(-5)).toBe('00:00.0');
  });

  it('writes the time control in seconds', () => {
    expect(formatTimeControl(60_000, 1_000)).toBe('60+1');
    expect(formatTimeControl(500, 0)).toBe('0.5+0');
  });

  it('formats a running time', () => {
    expect(formatDuration(0)).toBe('00:00');
    expect(formatDuration(600_000)).toBe('10:00');
    expect(formatDuration(36_000_000)).toBe('10:00:00');
    expect(formatDuration(65_400)).toBe('01:05');
    expect(formatDuration(3_725_000)).toBe('01:02:05');
  });
});

describe('time controls of F35', () => {
  const fischer = { initialMs: 60_000, incrementMs: 1_000 };
  const repeating = { initialMs: 300_000, incrementMs: 0, type: 'clock' as const, stages: [{ moves: 40, timeMs: 300_000, incrementMs: 0 }] };
  const classical = {
    initialMs: 7_200_000,
    incrementMs: 0,
    type: 'clock' as const,
    stages: [
      { moves: 40, timeMs: 7_200_000, incrementMs: 0 },
      { moves: null, timeMs: 3_600_000, incrementMs: 15_000 },
    ],
  };
  const perMove = { initialMs: 5_000, incrementMs: 0, type: 'movetime' as const, moveTimeMs: 5_000 };

  it('writes the short forms of the spec', () => {
    expect(shortForm(fischer)).toBe('60+1');
    expect(shortForm(repeating)).toBe('40/300');
    expect(shortForm(classical)).toBe('40/7200, 3600+15');
    expect(shortForm(perMove)).toBe('5 s/move');
  });

  it('scales by odds and writes the badge', () => {
    expect(oddsBadge(fischer, 200)).toBe('×2: 120+2');
    expect(oddsBadge(fischer, 150)).toBe('×1.5: 90+1.5');
    expect(oddsBadge(perMove, 50)).toBe('×0.5: 2.5 s/move');
    expect(oddsBadge(fischer, 100)).toBeNull();
    expect(oddsBadge(fischer, undefined)).toBeNull();
  });

  it('counts the moves to the control like the server', () => {
    expect(movesToControl(classical, 0)).toBe(40);
    expect(movesToControl(classical, 28)).toBe(12);
    expect(movesToControl(classical, 40)).toBeNull();
    expect(movesToControl(repeating, 41)).toBe(39);
    expect(movesToControl(repeating, 120)).toBe(40);
    expect(movesToControl(fischer, 3)).toBeNull();
    expect(movesToControl(perMove, 3)).toBeNull();
  });

  it('leaves out book moves and adds those before a replacement game', () => {
    const moves = [{ book: true }, { book: true }, {}, {}, {}];
    const start = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
    expect(clockMoves(moves, start, 'white')).toBe(2);
    expect(clockMoves(moves, start, 'black')).toBe(1);
    expect(clockMoves(moves, start, 'black', 10)).toBe(11);
    expect(clockMoves([{}], start.replace(' w ', ' b '), 'black')).toBe(1);
    const header = { timeControl: classical, startFen: start, whiteStartClockMoves: 27 };
    expect(toControlText(header, moves, 'white')).toBe('11 moves to the control');
    expect(toControlText({ ...header, whiteStartClockMoves: 37 }, moves, 'white')).toBe('1 move to the control');
    expect(toControlText({ timeControl: fischer, startFen: start }, moves, 'white')).toBeNull();
  });

  it('counts the time per side as the server does', () => {
    expect(timePerSide(fischer, 40)).toBe(100_000);
    expect(timePerSide(classical, 60)).toBe(7_200_000 + 3_600_000 + 20 * 15_000);
    expect(timePerSide(perMove, 60)).toBe(300_000);
  });

  it('shows both sides of a game with odds and marks a tournament with odds', () => {
    expect(headerShortForm({ timeControl: fischer, blackTimeControl: { initialMs: 120_000, incrementMs: 2_000 } })).toBe('60+1 / 120+2');
    expect(settingsShortForm({ ...fischer, timeControl: classical })).toBe('40/7200, 3600+15');
    expect(settingsShortForm({ ...fischer, timeOdds: { 'a/b/c': 200 } })).toBe('60+1 · time odds');
  });
});
