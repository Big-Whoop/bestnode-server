import type { Clocks, Color } from './types';

/** A side's time now: the running clock counts down from the moment its `clocks` arrived. */
export function remaining(clocks: Clocks, color: Color, receivedAt: number, now: number): number {
  const ms = color === 'white' ? clocks.whiteMs : clocks.blackMs;
  if (clocks.running !== color) {
    return Math.max(0, ms);
  }
  return Math.max(0, ms - Math.max(0, now - receivedAt));
}

/** `mm:ss`, from an hour on `HH:mm:ss`, every part two digits. */
function hms(totalSeconds: number): string {
  const two = (value: number) => String(value).padStart(2, '0');
  const hours = Math.floor(totalSeconds / 3600);
  const mmss = `${two(Math.floor((totalSeconds % 3600) / 60))}:${two(totalSeconds % 60)}`;
  return hours > 0 ? `${two(hours)}:${mmss}` : mmss;
}

/** `01:02:03`, `04:05`, and in the last ten seconds with tenths: `00:09.4`. */
export function formatClock(ms: number): string {
  const clamped = Math.max(0, ms);
  if (clamped < 10_000) {
    return `00:0${(Math.floor(clamped / 100) / 10).toFixed(1)}`;
  }
  return hms(Math.floor(clamped / 1000));
}

/** `60+1`, `0.5+0` in seconds. */
export function formatTimeControl(initialMs: number, incrementMs: number): string {
  const s = (ms: number) => (ms % 1000 === 0 ? String(ms / 1000) : (ms / 1000).toFixed(1));
  return `${s(initialMs)}+${s(incrementMs)}`;
}

/** A running time: `mm:ss`, from an hour on `HH:mm:ss`. */
export function formatDuration(ms: number): string {
  return hms(Math.max(0, Math.floor(ms / 1000)));
}
