import { describe, expect, it } from 'vitest';
import { arrows, brushes, lineWidth, MIN_WEIGHT, PALETTE, weight } from './arrows';
import type { Analysis, AnalysisLine } from './types';

function line(rank: number, pv: string[], score: AnalysisLine['score']): AnalysisLine {
  return { rank, pv, san: pv, score };
}

function analysis(...lines: AnalysisLine[]): Analysis {
  return { ply: 0, color: 'white', lines };
}

const all = { arrows: true, reply: true };

describe('arrows', () => {
  it('weighs a line by its gap to the best score', () => {
    expect(weight(0)).toBe(1);
    expect(weight(100)).toBeCloseTo(0.5);
    expect(weight(200)).toBe(MIN_WEIGHT);
    expect(weight(5000)).toBe(MIN_WEIGHT);
  });

  it('draws one arrow per line, coloured by rank and weighted by score, and the expected reply', () => {
    const shapes = arrows(
      analysis(line(1, ['e2e4', 'e7e5'], { cp: 40 }), line(2, ['d2d4'], { cp: 30 }), line(3, ['g2g4'], { cp: -200 })),
      all,
    );

    expect(shapes).toEqual([
      { orig: 'e2', dest: 'e4', brush: 'pv1-10', modifiers: { lineWidth: lineWidth(1) } },
      { orig: 'd2', dest: 'd4', brush: 'pv2-10', modifiers: { lineWidth: lineWidth(0.95) } },
      { orig: 'g2', dest: 'g4', brush: 'pv3-2', modifiers: { lineWidth: lineWidth(MIN_WEIGHT) } },
      { orig: 'e7', dest: 'e5', brush: 'reply', modifiers: { lineWidth: 3 } },
    ]);
    for (const shape of shapes) {
      expect(brushes()[shape.brush]).toBeDefined();
    }
    expect(brushes()['pv2-10'].color).toBe(PALETTE[1]);
    expect(brushes()['pv1-10'].opacity).toBeGreaterThan(brushes()['pv1-2'].opacity);
  });

  it('counts a mate as better than any score and orders by rank', () => {
    const shapes = arrows(analysis(line(2, ['d2d4'], { cp: 900 }), line(1, ['d1h5'], { mate: 2 })), all);

    expect(shapes.map((shape) => shape.brush)).toEqual(['pv1-10', 'pv2-2']);
  });

  it('marks a bound like an exact score and draws a line without a score by its rank', () => {
    const shapes = arrows(analysis(line(1, ['e2e4'], { cp: 10, bound: 'lower' }), line(2, ['d2d4'], null)), all);

    expect(shapes.map((shape) => shape.brush)).toEqual(['pv1-10', 'pv2-2']);
  });

  it('draws nothing when switched off and no reply when that is switched off or missing', () => {
    const a = analysis(line(1, ['e2e4', 'e7e5'], { cp: 40 }));
    expect(arrows(a, { arrows: false, reply: true })).toEqual([]);
    expect(arrows(a, { arrows: true, reply: false })).toHaveLength(1);
    expect(arrows(analysis(line(1, ['e2e4'], { cp: 40 })), all)).toHaveLength(1);
    expect(arrows(null, all)).toEqual([]);
  });
});
