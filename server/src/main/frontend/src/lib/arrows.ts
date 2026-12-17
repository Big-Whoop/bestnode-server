import { numeric } from './score';
import type { Analysis, AnalysisLine, Color } from './types';

/**
 * MultiPV arrows as the old enginetournament drew them (PvInfoHandler.calculateWeights and PvDrawer): the
 * best line green; a line less than BAD_MOVE_THRESHOLD worse than the best blue, its width and opacity
 * following its weight; every other line a thin, faint red.
 */

/** The centipawn gap to the best line from which a line counts as bad (enginetournament's default, 50). */
export const BAD_MOVE_THRESHOLD = 50;

export type ArrowKind = 'best' | 'good' | 'bad' | 'reply';

/** The CSS variable each kind is painted with; index.css sets them per theme. */
export const ARROW_COLORS: Record<ArrowKind, string> = {
  best: 'var(--arrow-best)',
  good: 'var(--arrow-good)',
  bad: 'var(--arrow-bad)',
  reply: 'var(--arrow-reply)',
};

export interface Arrow {
  orig: string;
  dest: string;
  kind: ArrowKind;
  /** 1 for the best line, falling linearly to 0 at BAD_MOVE_THRESHOLD; 0 for a bad line. */
  weight: number;
}

import { t } from './i18n';

export interface ArrowOptions {
  arrows: boolean;
  reply: boolean;
}

/** Which arrows the board shows: the side to move's lines, those and the expected reply of the other side, or none. */
export type ArrowMode = 'active' | 'both' | 'none';

// labels are getters, read in the language chosen when they are shown (F48)
export const ARROW_MODES: { mode: ArrowMode; readonly label: string; readonly title: string }[] = (
  ['active', 'both', 'none'] as const
).map((mode) => ({
  mode,
  get label() {
    return t(`arrows.${mode}`);
  },
  get title() {
    return t(`arrows.${mode}.title`);
  },
}));

export function arrowOptions(mode: ArrowMode): ArrowOptions {
  return { arrows: mode !== 'none', reply: mode === 'both' };
}

/** A stored mode, or the one the two switches before it stood for (`bestnode.arrows`, `bestnode.reply`). */
export function storedArrowMode(stored: string | null, arrows: string | null, reply: string | null): ArrowMode {
  if (stored === 'active' || stored === 'both' || stored === 'none') {
    return stored;
  }
  if (arrows === 'false') {
    return 'none';
  }
  return reply === 'false' ? 'active' : 'both';
}

/** The weight of each line, by rank, against the best score among the lines (calculateWeights). */
export function weights(lines: AnalysisLine[], threshold = BAD_MOVE_THRESHOLD): Map<number, number> {
  const scores = lines.map((line) => (line.score && (line.score.cp != null || line.score.mate != null) ? numeric(line.score) : 0));
  const max = Math.max(...scores);
  const min = Math.min(...scores);
  const result = new Map<number, number>();
  lines.forEach((line, index) => {
    const gap = max - scores[index];
    if (max - min === 0 || line.rank === 1) {
      result.set(line.rank, 1);
    } else if (gap < threshold) {
      result.set(line.rank, (threshold - gap) / threshold);
    } else {
      result.set(line.rank, 0);
    }
  });
  return result;
}

/** The kind of a line's arrow: the first line is the best, a line with any weight good, the rest bad. */
export function kindOf(rank: number, weight: number): ArrowKind {
  if (rank === 1) {
    return 'best';
  }
  return weight > 0 ? 'good' : 'bad';
}

/** The kind of every line of an analysis, by rank: what the analysis panel marks a line with. */
export function kinds(analysis: Analysis | null | undefined): Map<number, ArrowKind> {
  const result = new Map<number, ArrowKind>();
  if (!analysis || analysis.lines.length === 0) {
    return result;
  }
  weights(analysis.lines).forEach((weight, rank) => result.set(rank, kindOf(rank, weight)));
  return result;
}

/**
 * Arrows for an analysis, worst line first so the best is drawn on top, and the expected reply, the best
 * line's second move, as a thin grey arrow.
 */
export function arrows(analysis: Analysis | null | undefined, options: ArrowOptions): Arrow[] {
  if (!analysis || !options.arrows || analysis.lines.length === 0) {
    return [];
  }
  const lines = [...analysis.lines].sort((a, b) => a.rank - b.rank);
  const weighted = weights(lines);
  const result: Arrow[] = [];
  const reply = lines[0].pv[1];
  if (options.reply && reply) {
    result.push({ orig: reply.slice(0, 2), dest: reply.slice(2, 4), kind: 'reply', weight: 0.5 });
  }
  for (const line of [...lines].reverse()) {
    const first = line.pv[0];
    if (!first) {
      continue;
    }
    const weight = weighted.get(line.rank) ?? 0;
    result.push({ orig: first.slice(0, 2), dest: first.slice(2, 4), kind: kindOf(line.rank, weight), weight });
  }
  return result;
}

/** A square's centre on a board of 8 by 8 units, a1 bottom left for White. */
export function centre(square: string, orientation: Color): { x: number; y: number } {
  const file = square.charCodeAt(0) - 'a'.charCodeAt(0);
  const rank = Number(square[1]) - 1;
  const column = orientation === 'white' ? file : 7 - file;
  const row = orientation === 'white' ? 7 - rank : rank;
  return { x: column + 0.5, y: row + 0.5 };
}

export interface ArrowGeometry {
  /** The shaft, from the centre of the origin to the base of the head. */
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  /** The head's triangle, its tip on the centre of the destination. */
  head: string;
  strokeWidth: number;
  opacity: number;
}

/**
 * PvDrawer's Konva.Arrow on a board of 8 units: stroke width board/60 × (weight + 0.5), a head board/40 long
 * and wide, filled and stroked like the shaft, and opacity 0.6 × weight + 0.2.
 */
export function geometry(arrow: Arrow, orientation: Color): ArrowGeometry {
  const from = centre(arrow.orig, orientation);
  const to = centre(arrow.dest, orientation);
  const strokeWidth = (8 / 60) * (arrow.weight + 0.5);
  const pointer = 8 / 40;
  const dx = to.x - from.x;
  const dy = to.y - from.y;
  const length = Math.hypot(dx, dy) || 1;
  const ux = dx / length;
  const uy = dy / length;
  const baseX = to.x - ux * pointer;
  const baseY = to.y - uy * pointer;
  const half = pointer / 2;
  const head = [
    [to.x, to.y],
    [baseX - uy * half, baseY + ux * half],
    [baseX + uy * half, baseY - ux * half],
  ]
    .map(([x, y]) => `${round(x)},${round(y)}`)
    .join(' ');
  return {
    x1: round(from.x),
    y1: round(from.y),
    x2: round(baseX),
    y2: round(baseY),
    head,
    strokeWidth: round(strokeWidth),
    opacity: round(0.6 * arrow.weight + 0.2),
  };
}

function round(value: number): number {
  return Math.round(value * 10000) / 10000;
}
