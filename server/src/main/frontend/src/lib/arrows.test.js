import { describe, expect, it } from 'vitest';
import { arrowOptions, arrows, BAD_MOVE_THRESHOLD, centre, geometry, kinds, storedArrowMode, weights } from './arrows';
function line(rank, pv, score) {
    return { rank, pv, san: pv, score };
}
function analysis(...lines) {
    return { ply: 0, color: 'white', lines };
}
const all = { arrows: true, reply: true };
describe('arrows', () => {
    it('weighs lines like enginetournament: best 1, linear to 0 at the threshold, bad lines 0', () => {
        const w = weights([line(1, [], { cp: 40 }), line(2, [], { cp: 15 }), line(3, [], { cp: 40 - BAD_MOVE_THRESHOLD }), line(4, [], { cp: -300 })]);
        expect(w.get(1)).toBe(1);
        expect(w.get(2)).toBeCloseTo(0.5);
        expect(w.get(3)).toBe(0);
        expect(w.get(4)).toBe(0);
    });
    it('gives every line weight 1 when all scores are equal', () => {
        const w = weights([line(1, [], { cp: 0 }), line(2, [], { cp: 0 })]);
        expect([...w.values()]).toEqual([1, 1]);
    });
    it('draws the worst line first and the best on top, green, blue and red, with the reply below', () => {
        const shapes = arrows(analysis(line(1, ['e2e4', 'e7e5'], { cp: 40 }), line(2, ['d2d4'], { cp: 30 }), line(3, ['g2g4'], { cp: -200 })), all);
        expect(shapes).toEqual([
            { orig: 'e7', dest: 'e5', kind: 'reply', weight: 0.5 },
            { orig: 'g2', dest: 'g4', kind: 'bad', weight: 0 },
            { orig: 'd2', dest: 'd4', kind: 'good', weight: 0.8 },
            { orig: 'e2', dest: 'e4', kind: 'best', weight: 1 },
        ]);
    });
    it('counts a mate as better than any score', () => {
        const shapes = arrows(analysis(line(2, ['d2d4'], { cp: 900 }), line(1, ['d1h5'], { mate: 2 })), { arrows: true, reply: false });
        expect(shapes.map((shape) => shape.kind)).toEqual(['bad', 'best']);
    });
    it('marks the lines for the panel like their arrows', () => {
        const marks = kinds(analysis(line(1, ['e2e4'], { cp: 10 }), line(2, ['d2d4'], { cp: 0 }), line(3, ['a2a3'], { cp: -90 })));
        expect([...marks.entries()]).toEqual([
            [1, 'best'],
            [2, 'good'],
            [3, 'bad'],
        ]);
    });
    it('draws nothing when switched off and no reply when that is switched off or missing', () => {
        const a = analysis(line(1, ['e2e4', 'e7e5'], { cp: 40 }));
        expect(arrows(a, { arrows: false, reply: true })).toEqual([]);
        expect(arrows(a, { arrows: true, reply: false })).toHaveLength(1);
        expect(arrows(analysis(line(1, ['e2e4'], { cp: 40 })), all)).toHaveLength(1);
        expect(arrows(null, all)).toEqual([]);
    });
    it('places squares for either orientation', () => {
        expect(centre('a1', 'white')).toEqual({ x: 0.5, y: 7.5 });
        expect(centre('a1', 'black')).toEqual({ x: 7.5, y: 0.5 });
        expect(centre('h8', 'white')).toEqual({ x: 7.5, y: 0.5 });
    });
    it('sizes an arrow like PvDrawer: width board/60 × (weight + 0.5), head board/40, opacity 0.6w + 0.2', () => {
        const g = geometry({ orig: 'e2', dest: 'e4', kind: 'best', weight: 1 }, 'white');
        expect(g.strokeWidth).toBeCloseTo((8 / 60) * 1.5);
        expect(g.opacity).toBeCloseTo(0.8);
        expect([g.x1, g.y1]).toEqual([4.5, 6.5]);
        expect([g.x2, g.y2]).toEqual([4.5, 4.7]);
        expect(g.head).toBe('4.5,4.5 4.6,4.7 4.4,4.7');
        expect(geometry({ orig: 'e2', dest: 'e4', kind: 'bad', weight: 0 }, 'white').opacity).toBeCloseTo(0.2);
    });
    it('turns the arrow mode into options, and the old switches into a mode', () => {
        expect(arrowOptions('active')).toEqual({ arrows: true, reply: false });
        expect(arrowOptions('both')).toEqual({ arrows: true, reply: true });
        expect(arrowOptions('none')).toEqual({ arrows: false, reply: false });
        expect(storedArrowMode('active', 'false', 'false')).toBe('active');
        expect(storedArrowMode(null, null, null)).toBe('both');
        expect(storedArrowMode(null, 'true', 'false')).toBe('active');
        expect(storedArrowMode(null, 'false', 'true')).toBe('none');
    });
});
