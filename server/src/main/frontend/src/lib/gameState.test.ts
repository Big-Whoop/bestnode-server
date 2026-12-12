import { describe, expect, it } from 'vitest';
import {
  awayLeftMs,
  endText,
  lineSlots,
  scoreChart,
  following,
  initialState,
  panelAnalysis,
  reduce,
  shownAnalysis,
  shownPly,
  shownPonder,
} from './gameState';
import type { Analysis, GameView, MoveView } from './types';

function analysis(ply: number, color: 'white' | 'black', cp: number): Analysis {
  return { ply, color, lines: [{ rank: 1, pv: ['e2e4'], san: ['e4'], score: { cp }, depth: 10 }] };
}

function move(ply: number, uci: string, withAnalysis: boolean): MoveView {
  const color = ply % 2 === 1 ? 'white' : 'black';
  return {
    ply,
    color,
    uci,
    san: uci,
    thinkMs: 1000,
    clockMs: 59_000,
    lagCreditMs: 0,
    analysis: withAnalysis ? analysis(ply - 1, color, 10 * ply) : null,
  };
}

const view: GameView = {
  header: {
    id: 'g',
    round: '1',
    white: { client: 'w', engine: 'one' },
    black: { client: 'b', engine: 'two' },
    startFen: 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1',
    timeControl: { initialMs: 60_000, incrementMs: 1_000 },
    startedAt: '2026-12-12T10:00:00Z',
  },
  status: 'running',
  moves: [move(1, 'e2e4', true), move(2, 'e7e5', true)],
  clocks: { whiteMs: 59_000, blackMs: 59_000, running: 'white' },
  analysis: analysis(2, 'white', 30),
};

const live = reduce(initialState, { type: 'snapshot', view, at: 100 });

describe('game state', () => {
  it('takes the snapshot and follows the game', () => {
    expect(live.view).toBe(view);
    expect(live.clocksAt).toBe(100);
    expect(following(live)).toBe(true);
    expect(shownPly(live)).toBe(2);
    expect(shownAnalysis(live)).toEqual(view.analysis);
  });

  it('adds a move, clears the live analysis and ignores a move it already has', () => {
    const next = reduce(live, { type: 'move', move: { ...move(3, 'g1f3', true), fen: 'x' } });

    expect(next.view!.moves).toHaveLength(3);
    expect(next.view!.moves[2].fen).toBeUndefined();
    expect(next.view!.analysis).toBeNull();
    expect(reduce(next, { type: 'move', move: move(3, 'g1f3', true) })).toBe(next);
    expect(reduce(next, { type: 'move', move: move(5, 'a2a3', true) })).toBe(next);
  });

  it('takes the analysis of the current position only', () => {
    const fresh = analysis(2, 'white', 99);
    expect(reduce(live, { type: 'pv', analysis: fresh }).view!.analysis).toBe(fresh);
    expect(reduce(live, { type: 'pv', analysis: analysis(1, 'black', 5) })).toBe(live);
  });

  it('takes the clocks with the moment they arrived', () => {
    const next = reduce(live, { type: 'clocks', clocks: { whiteMs: 1, blackMs: 2, running: 'black' }, at: 500 });
    expect(next.view!.clocks.running).toBe('black');
    expect(next.clocksAt).toBe(500);
  });

  it('ends the game with the final clocks', () => {
    const next = reduce(live, {
      type: 'gameEnded',
      end: { result: '1-0', termination: 'normal', reason: 'checkmate', whiteMs: 10, blackMs: 20, endedAt: 'now' },
      at: 900,
    });
    expect(next.view!.status).toBe('finished');
    expect(next.view!.clocks).toEqual({ whiteMs: 10, blackMs: 20, running: null });
    expect(next.view!.analysis).toBeNull();
    expect(reduce(next, { type: 'pv', analysis: analysis(2, 'white', 1) })).toBe(next);
  });

  it('steps back to the analysis of the move played from a position, and returns to live', () => {
    const back = reduce(live, { type: 'select', ply: 1 });
    expect(following(back)).toBe(false);
    expect(shownPly(back)).toBe(1);
    expect(shownAnalysis(back)).toEqual(view.moves[1].analysis);
    expect(panelAnalysis(back, 'black')).toEqual(view.moves[1].analysis);
    expect(panelAnalysis(back, 'white')).toEqual(view.moves[0].analysis);

    const moved = reduce(back, { type: 'move', move: move(3, 'g1f3', false) });
    expect(shownPly(moved)).toBe(1);
    expect(moved.view!.moves).toHaveLength(3);

    expect(following(reduce(back, { type: 'select', ply: 2 }))).toBe(true);
    expect(following(reduce(back, { type: 'select', ply: null }))).toBe(true);
    expect(shownPly(reduce(back, { type: 'select', ply: -4 }))).toBe(0);
  });

  it('shows the live analysis in the panel of the side to move and the last move’s in the other', () => {
    expect(panelAnalysis(live, 'white')).toEqual(view.analysis);
    expect(panelAnalysis(live, 'black')).toEqual(view.moves[1].analysis);
  });

  it('puts each mover’s evaluation from White’s view in centipawns in its own series, per full move', () => {
    expect(scoreChart(view)).toEqual({ moves: [1], white: [10], black: [-20], whitePly: [1], blackPly: [2] });
  });

  it('keeps room in the panels for the most lines any analysis had', () => {
    expect(lineSlots(view)).toBe(1);
    expect(lineSlots({ ...view, moves: [] , analysis: null })).toBe(1);
  });

  it('shows the ponder analysis of the side that just moved until the next move', () => {
    const ponder = { color: 'black' as const, move: 'g1f3', san: 'Nf3', analysis: analysis(3, 'black', -20) };
    const pondering = reduce(live, { type: 'ponder', ponder });
    expect(shownPonder(pondering, 'black')).toEqual(ponder);
    expect(shownPonder(pondering, 'white')).toBeNull();
    expect(shownPonder(reduce(pondering, { type: 'select', ply: 1 }), 'black')).toBeNull();
    // Ponder analysis of another position is ignored.
    expect(reduce(live, { type: 'ponder', ponder: { ...ponder, analysis: analysis(2, 'black', 0) } })).toBe(live);
    const moved = reduce(pondering, { type: 'move', move: move(3, 'g1f3', false) });
    expect(shownPonder(moved, 'black')).toBeNull();
  });
});

describe('interrupted games', () => {
  const away = { color: 'black' as const, until: '2026-12-12T10:00:30Z' };

  it('shows a side that is away until it is back or the game ends', () => {
    const waiting = reduce(live, { type: 'away', away });
    expect(waiting.view!.away).toEqual([away]);
    expect(reduce(waiting, { type: 'away', away: { ...away, until: '2026-12-12T10:00:40Z' } }).view!.away).toHaveLength(1);
    expect(reduce(waiting, { type: 'back', color: 'black' }).view!.away).toEqual([]);
    const ended = reduce(waiting, {
      type: 'gameEnded',
      end: { termination: 'aborted', reason: "black's client lost its connection", endedAt: '2026-12-12T10:00:30Z', interrupted: true },
      at: 200,
    });
    expect(ended.view!.away).toEqual([]);
    expect(endText(ended.view!.end)).toBe("Interrupted (black's client lost its connection)");
  });

  it('counts down the time the game still waits, never below zero', () => {
    expect(awayLeftMs(away, Date.parse('2026-12-12T10:00:20Z'))).toBe(10_000);
    expect(awayLeftMs(away, Date.parse('2026-12-12T10:01:00Z'))).toBe(0);
  });

  it('words the other ends as before', () => {
    expect(endText({ result: '1-0', termination: 'normal', reason: 'checkmate', endedAt: '' })).toBe('1-0 · normal (checkmate)');
    expect(endText({ termination: 'aborted', endedAt: '' })).toBe('Not counted · aborted');
    expect(endText(null)).toBe('');
  });
});
