import { describe, expect, it } from 'vitest';
import { detailOf, partsOf, shortNames } from './names';
describe('names', () => {
    it('splits an entrant at its last slash', () => {
        expect(partsOf('peter-9950x/stockfish-19')).toEqual({ client: 'peter-9950x', engine: 'stockfish-19' });
        expect(partsOf('box-1')).toEqual({ client: null, engine: 'box-1' });
    });
    it('shows the engine alone unless two entrants run engines of the same name', () => {
        const name = shortNames(['a/stockfish-19', 'b/stockfish-19', 'a/coda-0.9.4', 'a/coda-0.9.4', null]);
        expect(name('a/coda-0.9.4')).toBe('coda-0.9.4');
        expect(name('a/stockfish-19')).toBe('a/stockfish-19');
        expect(name('b/stockfish-19')).toBe('b/stockfish-19');
        expect(name('c/unknown')).toBe('unknown');
    });
    it('joins engine name and client', () => {
        expect(detailOf('Stockfish 19', 'peter-9950x')).toBe('Stockfish 19 · peter-9950x');
        expect(detailOf(null, 'peter-9950x')).toBe('peter-9950x');
    });
});
