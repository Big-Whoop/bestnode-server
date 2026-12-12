import { numeric } from './score';
import type { Analysis } from './types';

/** Colours of lines by rank; rank 1 first. */
export const PALETTE = ['#15781b', '#1d4ed8', '#b91c1c', '#d97706', '#7c3aed', '#0e7490', '#be185d', '#4d7c0f'];

/** The score gap, in centipawns, at which an arrow is as thin and faint as it gets. */
export const FADE_GAP = 200;

export const MIN_WEIGHT = 0.15;

const STEPS = 10;

export interface Brush {
  key: string;
  color: string;
  opacity: number;
  lineWidth: number;
}

export interface Shape {
  orig: string;
  dest: string;
  brush: string;
  modifiers: { lineWidth: number };
}

export interface ArrowOptions {
  arrows: boolean;
  reply: boolean;
}

/** 1 for the best line, falling linearly to MIN_WEIGHT at a gap of FADE_GAP or more. */
export function weight(gap: number): number {
  const w = 1 - Math.max(0, gap) / FADE_GAP;
  return Math.max(MIN_WEIGHT, Math.min(1, w));
}

function step(w: number): number {
  return Math.round(w * STEPS);
}

function brushKey(rank: number, w: number): string {
  return `pv${((rank - 1) % PALETTE.length) + 1}-${step(w)}`;
}

export const REPLY_BRUSH: Brush = { key: 'reply', color: '#6b7280', opacity: 0.7, lineWidth: 6 };

/** Every brush an arrow may use: one per colour and weight step, and the reply's. */
export function brushes(): Record<string, Brush> {
  const all: Record<string, Brush> = { reply: REPLY_BRUSH };
  PALETTE.forEach((color, index) => {
    for (let s = 0; s <= STEPS; s++) {
      const w = s / STEPS;
      const key = `pv${index + 1}-${s}`;
      all[key] = { key, color, opacity: 0.3 + 0.6 * w, lineWidth: 10 };
    }
  });
  return all;
}

/** The arrow width for a weight, in chessground's units. */
export function lineWidth(w: number): number {
  return Math.round(3 + 9 * w);
}

/**
 * Arrows for an analysis: one per line from its first move, coloured by rank and weighted by its gap to the
 * best line's score; and the expected reply, the best line's second move, as a thin grey arrow.
 */
export function arrows(analysis: Analysis | null | undefined, options: ArrowOptions): Shape[] {
  if (!analysis || !options.arrows || analysis.lines.length === 0) {
    return [];
  }
  const lines = [...analysis.lines].sort((a, b) => a.rank - b.rank);
  const scored = lines.filter((line) => line.score && (line.score.cp != null || line.score.mate != null));
  const best = scored.length > 0 ? Math.max(...scored.map((line) => numeric(line.score!))) : 0;
  const shapes: Shape[] = [];
  for (const line of lines) {
    const first = line.pv[0];
    if (!first) {
      continue;
    }
    const hasScore = line.score && (line.score.cp != null || line.score.mate != null);
    const w = hasScore ? weight(best - numeric(line.score!)) : line.rank === 1 ? 1 : MIN_WEIGHT;
    shapes.push({
      orig: first.slice(0, 2),
      dest: first.slice(2, 4),
      brush: brushKey(line.rank, w),
      modifiers: { lineWidth: lineWidth(w) },
    });
  }
  const reply = lines[0].pv[1];
  if (options.reply && reply) {
    shapes.push({ orig: reply.slice(0, 2), dest: reply.slice(2, 4), brush: REPLY_BRUSH.key, modifiers: { lineWidth: 6 } });
  }
  return shapes;
}
