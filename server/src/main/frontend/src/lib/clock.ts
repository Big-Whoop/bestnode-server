import type { Clocks, Color } from './types';

/** A side's time now: the running clock counts down from the moment its `clocks` arrived. */
export function remaining(clocks: Clocks, color: Color, receivedAt: number, now: number): number {
  const ms = color === 'white' ? clocks.whiteMs : clocks.blackMs;
  if (clocks.running !== color) {
    return Math.max(0, ms);
  }
  return Math.max(0, ms - Math.max(0, now - receivedAt));
}

/** `1:02:03`, `4:05`, and in the last ten seconds `9.4`. */
export function formatClock(ms: number): string {
  const clamped = Math.max(0, ms);
  if (clamped < 10_000) {
    return (Math.floor(clamped / 100) / 10).toFixed(1);
  }
  const total = Math.floor(clamped / 1000);
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  const ss = String(seconds).padStart(2, '0');
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, '0')}:${ss}` : `${minutes}:${ss}`;
}

/** `60+1`, `0.5+0` in seconds. */
export function formatTimeControl(initialMs: number, incrementMs: number): string {
  const s = (ms: number) => (ms % 1000 === 0 ? String(ms / 1000) : (ms / 1000).toFixed(1));
  return `${s(initialMs)}+${s(incrementMs)}`;
}

/** A running time: `m:ss`, from an hour on `h:mm:ss`. */
export function formatDuration(ms: number): string {
  const total = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = String(total % 60).padStart(2, '0');
  return hours > 0 ? `${hours}:${String(minutes).padStart(2, '0')}:${seconds}` : `${minutes}:${seconds}`;
}
