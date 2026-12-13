import { describe, expect, it } from 'vitest';
import { formatClock, formatDuration, formatTimeControl, remaining } from './clock';
describe('clock', () => {
    const clocks = { whiteMs: 60_000, blackMs: 50_000, running: 'white' };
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
