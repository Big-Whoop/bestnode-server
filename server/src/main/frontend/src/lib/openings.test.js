import { describe, expect, it } from 'vitest';
import { afterBook, bookPlies, openingLabel, openingShort, openingsText, positionsPerText } from './openings';
const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';
describe('openings (F19)', () => {
    it('names the book in the settings line', () => {
        expect(openingsText(null)).toBeNull();
        expect(openingsText({ book: 'b', bookName: 'UHO 2024', order: 'random', plies: 16 })).toBe('Book: UHO 2024 (random, 16 plies)');
        expect(openingsText({ book: 'b', bookName: 'UHO 2024', order: 'sequential', start: 3 })).toBe('Book: UHO 2024 (in order from line 3)');
        expect(positionsPerText({ positionsPer: 'encounter' })).toBe('positions per pairing');
        expect(positionsPerText({ positionsPer: null })).toBeNull();
    });
    it('labels an opening with and without a name', () => {
        const opening = { book: 'UHO 2024', number: 1234, name: 'Sicilian, Najdorf', moves: ['e2e4'] };
        expect(openingLabel(opening)).toBe('Sicilian, Najdorf · UHO 2024 #1234');
        expect(openingLabel({ ...opening, name: null })).toBe('UHO 2024 #1234');
        expect(openingShort(opening)).toBe('Sicilian, Najdorf (line 1234)');
        expect(openingShort({ ...opening, name: null })).toBe('line 1234');
    });
    it('finds the position after the book and counts the book moves', () => {
        expect(afterBook(START, { book: 'b', number: 1, moves: ['e2e4', 'c7c5'] })).toBe('rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2');
        expect(bookPlies([{ book: true }, { book: true }, { book: null }, { book: true }])).toBe(2);
        expect(bookPlies([])).toBe(0);
    });
});
