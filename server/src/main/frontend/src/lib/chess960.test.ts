import { describe, expect, it } from 'vitest';
import { backRank, chess960Label, dfrcLabelOf, dfrcOf, dfrcStartFen, numberOf, POSITIONS, positionShort, positionsText, startFen } from './chess960';
import { positions } from './positions';

describe('chess960', () => {
  it('knows the well-known numbers', () => {
    expect(backRank(518)).toBe('RNBQKBNR');
    expect(backRank(0)).toBe('BBQNNRKR');
    expect(backRank(959)).toBe('RKRNNQBB');
    expect(backRank(105)).toBe('QNRBBNKR');
    expect(startFen(518)).toBe('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
  });

  it('maps every number to a legal back rank and back', () => {
    const ranks = new Set<string>();
    for (let n = 0; n < POSITIONS; n++) {
      const rank = backRank(n);
      ranks.add(rank);
      const bishops = [...rank].flatMap((piece, file) => (piece === 'B' ? [file % 2] : []));
      expect(bishops.sort()).toEqual([0, 1]);
      const [rookA, rookH] = [rank.indexOf('R'), rank.lastIndexOf('R')];
      expect(rookA < rank.indexOf('K') && rank.indexOf('K') < rookH).toBe(true);
      expect(numberOf(startFen(n))).toBe(n);
    }
    expect(ranks.size).toBe(POSITIONS);
    expect(() => backRank(960)).toThrow(RangeError);
  });

  it('reads Shredder castling rights and refuses other positions', () => {
    expect(numberOf('qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w HChc - 0 1')).toBe(105);
    expect(numberOf('qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w K - 0 1')).toBeNull();
    expect(numberOf('qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w CHch - 0 1')).toBeNull();
    expect(numberOf('qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w KQkq - 3 1')).toBeNull();
    expect(numberOf('qnrbbnkr/pppppppp/8/8/4P3/8/PPPP1PPP/QNRBBNKR b KQkq - 0 1')).toBeNull();
    expect(numberOf('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR w KQkq - 0 1')).toBeNull();
    expect(chess960Label(startFen(345))).toBe('Chess960 #345');
    expect(chess960Label('qnkr3r/pppbbppp/3pp1n1/8/P7/1P4NP/2PPPPP1/QNRBBRK1 w - - 1 7')).toBe('Chess960');
  });

  it('replays a Chess960 game with both castles written as king takes rook', () => {
    const moves = ['f1g3', 'f8g6', 'g1h1', 'e7e6', 'a2a3', 'd8e7', 'b2b3', 'd7d6', 'h2h3', 'e8d7', 'a3a4', 'g8c8'];
    const all = positions(startFen(105), moves);

    expect(all).toHaveLength(moves.length + 1);
    expect(all[3].fen).toBe('qnrbb1kr/pppppppp/6n1/8/8/6N1/PPPPPPPP/QNRBBRK1 b kq - 3 2');
    expect(all[3].lastMove).toEqual(['g1', 'h1']);
    expect(all.at(-1)!.fen).toBe('qnkr3r/pppbbppp/3pp1n1/8/P7/1P4NP/2PPPPP1/QNRBBRK1 w - - 1 7');
    expect(all.at(-1)!.lastMove).toEqual(['g8', 'c8']);
  });

  it('names the positions of a tournament', () => {
    expect(positionsText({ variant: 'standard', startFens: [] })).toBeNull();
    expect(positionsText({ startFens: ['a', 'b', 'c'] })).toBe('3 start positions');
    expect(positionsText({ variant: 'chess960', chess960Positions: [], startFens: [] })).toBe('positions picked at random at the start');
    expect(positionsText({ variant: 'chess960', chess960Positions: [12, 345, 700], startFens: [] })).toBe('positions 12, 345, 700');
  });

  it('names DFRC positions by their two numbers (F39)', () => {
    for (const [white, black] of [
      [518, 312],
      [0, 959],
      [959, 0],
      [709, 518],
    ]) {
      expect(dfrcOf(dfrcStartFen(white, black))).toEqual({ white, black });
    }
    expect(dfrcStartFen(518, 0)).toBe('bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1');
    expect(dfrcOf('bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAhf - 0 1')).toEqual({ white: 518, black: 0 });
    expect(dfrcOf('bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1')).toBeNull();
    expect(dfrcStartFen(105, 105)).toBe(startFen(105));
    expect(chess960Label(dfrcStartFen(518, 312))).toBe('DFRC 518/312');
    expect(chess960Label(startFen(312))).toBe('Chess960 #312');
    expect(dfrcLabelOf(startFen(312))).toBeNull();
    expect(positionShort(dfrcStartFen(518, 312))).toBe('DFRC 518/312');
    expect(positionShort(startFen(12))).toBe('#12');
    expect(numberOf(dfrcStartFen(518, 312))).toBeNull();
  });

  it('describes DFRC settings and hints at one colour only (F39)', () => {
    const base = { variant: 'chess960', startFens: [] };
    expect(positionsText({ ...base, chess960Draw: 'dfrc', gamesPerEncounter: 2 })).toBe('DFRC drawn');
    expect(positionsText({ ...base, dfrcPositions: [{ white: 1, black: 2 }], cycles: 2 })).toBe('1 DFRC position');
    expect(positionsText({ ...base, chess960Draw: 'dfrc' })).toBe('DFRC drawn (DFRC positions are played with one colour only)');
    expect(positionsText({ ...base, chess960Draw: 'chess960' })).toBe('positions picked at random at the start');
  });
});
