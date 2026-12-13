import { describe, expect, it } from 'vitest';
import { moveNumber, numberedLine, positions } from './positions';
const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
describe('positions', () => {
    it('plays the moves from the start position', () => {
        const all = positions(START, ['f2f3', 'e7e5', 'g2g4', 'd8h4']);
        expect(all).toHaveLength(5);
        expect(all[0].lastMove).toBeUndefined();
        expect(all[1].turn).toBe('black');
        expect(all[4].lastMove).toEqual(['d8', 'h4']);
        expect(all[4].check).toBe(true);
        expect(all[4].fen.startsWith('rnb1kbnr/pppp1ppp/8/4p3/6Pq/5P2/PPPPP2P/RNBQKBNR w')).toBe(true);
    });
    it('castles from the UCI king move', () => {
        const all = positions('r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1', ['e1g1', 'e8c8']);
        expect(all).toHaveLength(3);
        expect(all[2].fen).toBe('2kr3r/8/8/8/8/8/8/R4RK1 w - - 2 2');
        expect(all[2].lastMove).toEqual(['e8', 'c8']);
    });
    it('stops at a move it cannot play', () => {
        expect(positions(START, ['e2e4', 'e2e4', 'e7e5'])).toHaveLength(2);
    });
    it('numbers moves from a set-up position', () => {
        const fen = 'k7/8/8/8/8/8/1p6/K7 b - - 0 40';
        expect(moveNumber(fen, 0)).toEqual({ number: 40, color: 'black' });
        expect(moveNumber(fen, 1)).toEqual({ number: 41, color: 'white' });
        expect(numberedLine(['b1=Q+', 'Kxb1'], fen, 0)).toBe('40... b1=Q+ 41. Kxb1');
        expect(numberedLine(['b1=Q+', 'Kxb1'], fen, 0, false)).toBe('b1=Q+ 41. Kxb1');
        expect(numberedLine(['e4', 'e5', 'Nf3'], START, 0)).toBe('1. e4 e5 2. Nf3');
        expect(numberedLine(['e5', 'Nf3'], START, 1)).toBe('1... e5 2. Nf3');
        expect(numberedLine(['e5', 'Nf3'], START, 1, false)).toBe('e5 2. Nf3');
        expect(numberedLine(['e4', 'e5', 'Nf3'], START, 0, false)).toBe('e4 e5 2. Nf3');
    });
});
