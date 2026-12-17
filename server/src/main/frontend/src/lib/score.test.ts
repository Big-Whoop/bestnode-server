import { describe, expect, it } from 'vitest';
import { formatCp, formatScore, formatWdl, graphValue, MATE_VALUE, numeric, whiteView, resultShare, winShare } from './score';

describe('score', () => {
  it('turns a score to White’s view', () => {
    expect(whiteView({ cp: 35 }, 'black')).toEqual({ cp: -35, mate: undefined, bound: undefined });
    expect(whiteView({ mate: 3, bound: 'lower' }, 'black')).toEqual({ cp: undefined, mate: -3, bound: 'upper' });
    expect(whiteView({ cp: 35 }, 'white')).toEqual({ cp: 35 });
  });

  it('formats centipawns, mates and bounds', () => {
    expect(formatScore({ cp: 35 }, 'white')).toBe('+0.35');
    expect(formatScore({ cp: 120 }, 'black')).toBe('-1.20');
    expect(formatScore({ cp: 0 }, 'black')).toBe('0.00');
    expect(formatScore({ mate: 5 }, 'white')).toBe('#5');
    expect(formatScore({ mate: 3 }, 'black')).toBe('#-3');
    expect(formatScore({ cp: 50, bound: 'lower' }, 'white')).toBe('≥+0.50');
    expect(formatScore({ cp: 50, bound: 'lower' }, 'black')).toBe('≤-0.50');
    expect(formatScore(null, 'white')).toBe('');
    expect(formatScore({}, 'white')).toBe('');
  });

  it('ranks a mate above any centipawn score and a short mate above a long one', () => {
    expect(numeric({ mate: 1 })).toBeGreaterThan(numeric({ mate: 5 }));
    expect(numeric({ mate: 5 })).toBeGreaterThan(numeric({ cp: 5000 }));
    expect(numeric({ mate: -5 })).toBeGreaterThan(numeric({ mate: -1 }));
    expect(numeric({ mate: -1 })).toBeLessThan(numeric({ cp: -5000 }));
    expect(numeric({ mate: 1 })).toBe(MATE_VALUE - 1);
  });

  it('clips graph values and puts mates at the edge', () => {
    expect(graphValue({ cp: 2500 }, 'white')).toBe(10);
    expect(graphValue({ cp: 150 }, 'black')).toBe(-1.5);
    expect(graphValue({ mate: 2 }, 'black')).toBe(-10);
    expect(graphValue({ mate: -2 }, 'black')).toBe(10);
    expect(graphValue(undefined, 'white')).toBeNull();
  });

  it('writes a score in centipawns from White’s view', () => {
    expect(formatCp({ cp: 25 }, 'white')).toBe('cp +25');
    expect(formatCp({ cp: 25 }, 'black')).toBe('cp -25');
    expect(formatCp({ cp: 0 }, 'white')).toBe('cp 0');
    expect(formatCp({ mate: 3 }, 'black')).toBe('#-3');
    expect(formatCp({ cp: 30, bound: 'lower' }, 'white')).toBe('cp ≥+30');
    expect(formatCp(null, 'white')).toBe('');
  });

  it('writes win, draw and loss chances from White’s view', () => {
    const score = { cp: 0, wdl: { win: 30, draw: 960, loss: 10 } };
    expect(formatWdl(score, 'white')).toBe('wdl 30 960 10');
    expect(formatWdl(score, 'black')).toBe('wdl 10 960 30');
    expect(formatWdl({ cp: 0 }, 'white')).toBe('');
  });
});

describe('winShare', () => {
  it("turns a score from White's view into White's share of the bar", () => {
    expect(winShare(null, 'white')).toBeNull();
    expect(winShare({ cp: 0 }, 'white')).toBe(0.5);
    expect(winShare({ cp: 100 }, 'black')).toBeCloseTo(0.591, 3);
    expect(winShare({ mate: 2 }, 'black')).toBe(1);
    expect(winShare({ mate: -1 }, 'white')).toBe(0);
    expect(winShare({ mate: 0 }, 'white')).toBe(0);
    expect(winShare({ mate: 0 }, 'black')).toBe(1);
    expect(resultShare('1-0')).toBe(1);
    expect(resultShare(null)).toBeNull();
  });
});
