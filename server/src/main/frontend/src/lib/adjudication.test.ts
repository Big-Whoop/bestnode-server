import { describe, expect, it } from 'vitest';
import casesText from '../../../../test/resources/adjudication-cases.json?raw';
import { MATE, moveScore, pliesOf, progress, rulesText, tablebaseWarning, verdict, type Ply } from './adjudication';
import { positions } from './positions';
import type { Adjudication, Color, MoveView } from './types';

interface Case {
  name: string;
  rules: Adjudication;
  plies: Ply[];
  verdict: { result: string; reason: string } | null;
}

const cases: Case[] = JSON.parse(casesText);

describe('the shared adjudication cases (the server runs them too)', () => {
  it.each(cases.map((example) => [example.name, example] as const))('%s', (_, example) => {
    expect(verdict(example.rules, example.plies)).toEqual(example.verdict);
  });
});

function moves(colors: Color[], cps: (number | null)[]): Pick<MoveView, 'color' | 'analysis'>[] {
  return colors.map((color, i) => ({
    color,
    analysis:
      cps[i] == null
        ? null
        : { ply: i, color, lines: [{ rank: 1, score: { cp: cps[i] }, pv: ['e2e4'], san: ['e4'] }] },
  }));
}

describe('plies of a game', () => {
  it('takes the move numbers and the quiet moves from the positions', () => {
    const fens = positions('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1', ['g1f3', 'e7e5', 'f3e5']).map(
      (position) => position.fen,
    );

    const plies = pliesOf(moves(['white', 'black', 'white'], [10, null, 30]), fens);

    expect(plies).toEqual([
      { color: 'white', move: 1, score: 10, quiet: true },
      { color: 'black', move: 1, score: null, quiet: false },
      { color: 'white', move: 2, score: 30, quiet: false },
    ]);
  });

  it('counts a Chess960 castle, king onto its own rook, as quiet', () => {
    // #105 QNRBBNKR: white castles short with the king on g1 already
    const start = 'qnrbbnkr/pppppppp/8/8/8/8/PPPPPPPP/QNRBBNKR w HChc - 0 1';
    const fens = positions(start, ['f1g3', 'f8g6', 'g1h1', 'b8c6']).map((position) => position.fen);
    const rules: Adjudication = { draw: { fromMove: 1, moves: 2, withinCp: 20, quietOnly: true } };

    const plies = pliesOf(moves(['white', 'black', 'white', 'black'], [0, 0, 0, 0]), fens);

    expect(fens).toHaveLength(5);
    expect(plies.map((ply) => ply.quiet)).toEqual([true, true, true, true]);
    expect(verdict(rules, plies)?.reason).toBe(
      'draw rule: both engines within ±0.20 for 2 moves, without captures or pawn moves',
    );
    const pawnMove = positions(start, ['f1g3', 'f8g6', 'g1h1', 'e7e6']).map((position) => position.fen);
    expect(verdict(rules, pliesOf(moves(['white', 'black', 'white', 'black'], [0, 0, 0, 0]), pawnMove))).toBeNull();
  });

  it('counts mates beyond every centipawn value', () => {
    const mate = (value: number) => ({ analysis: { ply: 0, color: 'white' as Color, lines: [{ rank: 1, score: { mate: value }, pv: [], san: [] }] } });
    expect(moveScore(mate(3))).toBe(MATE);
    expect(moveScore(mate(-1))).toBe(-MATE);
    expect(moveScore({ analysis: null })).toBeNull();
  });
});

describe('progress for the info box', () => {
  const rules: Adjudication = {
    draw: { fromMove: 34, moves: 8, withinCp: 20, quietOnly: false },
    win: { moves: 3, atLeastCp: 600, bothAgree: false },
    maxMoves: 200,
  };

  it('counts the level moves, the side on its way to a win and the move number', () => {
    const plies: Ply[] = [
      { color: 'white', move: 60, score: 100, quiet: true },
      { color: 'black', move: 60, score: -700, quiet: true },
      { color: 'white', move: 61, score: 10, quiet: true },
      { color: 'black', move: 61, score: -650, quiet: true },
    ];

    expect(progress(rules, plies, '8/8/8/8/8/8/8/K1k5 w - - 24 62')).toEqual({
      draw: { count: 0, of: 8 },
      win: { winner: 'white', count: 2, of: 3 },
      moves: { number: 61, of: 200 },
      fifty: 12,
    });
  });

  it('counts a level run in moves of each engine', () => {
    const plies: Ply[] = Array.from({ length: 11 }, (_, i) => ({
      color: (i % 2 === 0 ? 'white' : 'black') as Color,
      move: 40 + Math.floor(i / 2),
      score: 0,
      quiet: true,
    }));

    expect(progress({ draw: rules.draw }, plies, '8/8/8/8/8/8/8/K1k5 b - - 0 45').draw).toEqual({ count: 5, of: 8 });
    expect(progress(null, plies, '8/8/8/8/8/8/8/K1k5 b - - 0 45')).toEqual({ fifty: 0 });
  });
});

describe('tablebases on the tournament page (F16)', () => {
  it('names the rule in one line', () => {
    expect(rulesText({ tablebase: { maxPieces: 6, results: 'all', ignore50: false } })).toEqual(['Tablebases: up to 6 pieces, wins and draws']);
    expect(rulesText({ tablebase: { maxPieces: 5, results: 'draws', ignore50: true } })).toEqual([
      'Tablebases: up to 5 pieces, only draws, 50-move rule ignored',
    ]);
  });

  it('warns when the server has fewer pieces than the rule asks for', () => {
    const rules: Adjudication = { tablebase: { maxPieces: 6, results: 'all', ignore50: false } };

    expect(tablebaseWarning(rules, 6)).toBeNull();
    expect(tablebaseWarning(rules, null)).toBeNull();
    expect(tablebaseWarning({}, 0)).toBeNull();
    expect(tablebaseWarning(rules, 5)).toBe(
      'Tablebases are available only up to 5 pieces on this server; positions with 6 pieces are played out.',
    );
    expect(tablebaseWarning(rules, 0)).toBe('This server has no tablebases now; positions are played out.');
  });
});
