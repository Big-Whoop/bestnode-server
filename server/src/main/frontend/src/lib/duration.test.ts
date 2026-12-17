import { describe, expect, it } from 'vitest';
import { durationLine, durationMs, durationShort, formatDuration } from './duration';

const time = (iso: string) => new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
const local = (day: number, hour: number, minute = 0) => new Date(2026, 11, day, hour, minute).toISOString();
const NOW = new Date(2026, 11, 15, 18, 0).getTime();

describe('tournament duration', () => {
  it('reads as minutes, hours and days', () => {
    expect(formatDuration(20_000)).toBe('under 1 min');
    expect(formatDuration(42 * 60_000)).toBe('42 min');
    expect(formatDuration(3 * 3_600_000)).toBe('3 h');
    expect(formatDuration(3 * 3_600_000 + 5 * 60_000 + 59_000)).toBe('3 h 5 min');
    expect(formatDuration(52 * 3_600_000 + 30 * 60_000)).toBe('2 d 4 h');
    expect(formatDuration(-5)).toBe('under 1 min');
  });

  it('runs from the start to the end, or to now while it runs', () => {
    const finished = { status: 'finished' as const, startedAt: local(15, 14, 3), endedAt: local(15, 17, 8) };
    expect(durationMs(finished, NOW)).toBe((3 * 60 + 5) * 60_000);
    expect(durationShort(finished, NOW)).toBe('3 h 5 min');
    expect(durationLine(finished, NOW, time)).toBe(`3 h 5 min, today at ${time(local(15, 14, 3))} to ${time(local(15, 17, 8))}`);

    const running = { status: 'running' as const, startedAt: local(15, 17, 18) };
    expect(durationShort(running, NOW)).toBe('running 42 min');
    expect(durationLine(running, NOW, time)).toBe(`42 min so far, since today at ${time(local(15, 17, 18))}`);
  });

  it('names the end day when it ended on another day', () => {
    const overnight = { status: 'cancelled' as const, startedAt: local(14, 22, 0), endedAt: local(15, 1, 30) };
    expect(durationLine(overnight, NOW, time)).toBe(
      `3 h 30 min, ${new Date(local(14, 22)).toLocaleDateString('en-GB')} at ${time(local(14, 22))} to today at ${time(local(15, 1, 30))}`,
    );
  });

  it('has none before the start', () => {
    expect(durationShort({ status: 'registering', startedAt: null }, NOW)).toBeNull();
    expect(durationLine({ status: 'cancelled', startedAt: null, endedAt: local(15, 9) }, NOW)).toBeNull();
  });
});
