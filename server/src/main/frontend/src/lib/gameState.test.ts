import { describe, expect, it } from 'vitest';
import {
  endReason,
  endText,
  gameDurationMs,
  isStandardStart,
  lineRows,
  lineSlots,
  statusText,
  scoreChart,
  graphLimit,
  graphTicks,
  following,
  initialState,
  panelAnalysis,
  reduce,
  shownAnalysis,
  shownEval,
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

  it('starts the graph at the first engine move after the book (F19)', () => {
    const book = (ply: number, uci: string) => ({ ...move(ply, uci, false), analysis: null, book: true });
    const engine = (ply: number, uci: string) => ({ ...move(ply, uci, false), analysis: analysis(ply, ply % 2 === 1 ? 'white' : 'black', 30) });
    const fromBook = { ...view, moves: [book(1, 'e2e4'), book(2, 'c7c5'), book(3, 'g1f3'), engine(4, 'd7d6'), engine(5, 'd2d4')] };
    const chart = scoreChart(fromBook);
    expect(chart.moves).toEqual([2, 3]);
    expect(chart.whitePly).toEqual([null, 5]);
    expect(chart.blackPly).toEqual([4, null]);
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

describe('away sides and interrupted games', () => {
  const away = { color: 'black' as const, since: '2026-12-12T10:00:30Z' };

  it('shows a side that is away until it is back or the game ends', () => {
    const waiting = reduce(live, { type: 'away', away });
    expect(waiting.view!.away).toEqual([away]);
    expect(reduce(waiting, { type: 'away', away: { ...away, since: '2026-12-12T10:00:40Z' } }).view!.away).toHaveLength(1);
    expect(reduce(waiting, { type: 'back', color: 'black' }).view!.away).toEqual([]);
    const ended = reduce(waiting, {
      type: 'gameEnded',
      end: { result: '1-0', termination: 'time forfeit', reason: "black's flag fell", endedAt: '2026-12-12T10:01:30Z' },
      at: 200,
    });
    expect(ended.view!.away).toEqual([]);
    expect(endText(ended.view!.end)).toBe("1-0 · time forfeit (black's flag fell)");
  });

  it('words a game the server interrupted', () => {
    expect(endText({ termination: 'aborted', reason: 'the server restarted', endedAt: '', interrupted: true })).toBe(
      'Interrupted (the server restarted)',
    );
  });

  it('words the other ends as before', () => {
    expect(endText({ result: '1-0', termination: 'normal', reason: 'checkmate', endedAt: '' })).toBe('1-0 · normal (checkmate)');
    expect(endText({ termination: 'aborted', endedAt: '' })).toBe('Not counted · aborted');
    expect(endText(null)).toBe('');
  });

  it('tells the standard start from a FEN of its own, move counters aside', () => {
    expect(isStandardStart('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1')).toBe(true);
    expect(isStandardStart('rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 3 7')).toBe(true);
    expect(isStandardStart('rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1')).toBe(false);
  });

  it('gives the status in a word', () => {
    expect(statusText({ status: 'running' })).toBe('Running');
    expect(statusText({ status: 'finished', end: { result: '1-0', termination: 'normal', endedAt: '' } })).toBe('1–0');
    expect(statusText({ status: 'finished', end: { result: '0-1', termination: 'normal', endedAt: '' } })).toBe('0–1');
    expect(statusText({ status: 'finished', end: { result: '1/2-1/2', termination: 'normal', endedAt: '' } })).toBe('½–½');
    expect(statusText({ status: 'finished', end: { termination: 'aborted', endedAt: '', interrupted: true } })).toBe('Interrupted');
    expect(statusText({ status: 'finished', end: { termination: 'aborted', endedAt: '' } })).toBe('Not counted');
  });

  it('says short why a game ended', () => {
    const end = (termination: string, reason?: string) => ({ termination, reason, endedAt: '' });
    expect(endReason(end('normal', 'checkmate'))).toBe('Mate');
    expect(endReason(end('normal', 'stalemate'))).toBe('Stalemate');
    expect(endReason(end('normal', 'fifty-move rule'))).toBe('50 moves');
    expect(endReason(end('adjudication', 'draw rule: both engines within ±0.20 for 8 moves'))).toBe('Draw rule');
    expect(endReason(end('adjudication', 'tablebase: KQvK, win for white'))).toBe('Tablebase KQvK');
    expect(endReason(end('adjudication', 'move limit: 200 moves'))).toBe('Move limit');
    expect(endReason(end('normal', 'threefold repetition'))).toBe('Repeated position');
    expect(endReason(end('normal', 'insufficient material'))).toBe('Insufficient material');
    expect(endReason(end('time forfeit', "white's flag fell"))).toBe('Clock');
    expect(endReason(end('abandoned', "black's engine failed: crash"))).toBe("Black's engine failed: crash");
    expect(endReason(end('aborted'))).toBe('Aborted');
    expect(endReason(null)).toBe('');
  });

  it('measures how long a game took, or has taken while it runs, from its first clock', () => {
    const header = { ...view.header, startedAt: '2026-12-12T09:59:00Z', playStartedAt: '2026-12-12T10:00:00Z' };
    const now = Date.parse('2026-12-12T10:05:00Z');
    expect(gameDurationMs({ header, status: 'running' }, now)).toBe(300_000);
    expect(gameDurationMs({ header, status: 'finished', end: { termination: 'normal', endedAt: '2026-12-12T10:01:30Z' } }, now)).toBe(90_000);
    expect(gameDurationMs({ header, status: 'finished', end: null }, now)).toBeNull();
  });

  it('has no duration while the game waits for its engines or followers', () => {
    const header = { ...view.header, startedAt: '2026-12-12T10:00:00Z', playStartedAt: null };
    expect(gameDurationMs({ header, status: 'running' }, Date.parse('2026-12-12T10:00:20Z'))).toBeNull();
  });

  it('counts a game stored before the first clock was kept from its assignment', () => {
    const header = { ...view.header, startedAt: '2026-12-12T10:00:00Z' };
    const end = { termination: 'normal' as const, endedAt: '2026-12-12T10:01:30Z' };
    expect(gameDurationMs({ header, status: 'finished', end }, 0)).toBe(90_000);
  });

  it('learns when the first clock started', () => {
    const state = reduce({ ...initialState, view }, { type: 'playStarted', at: '2026-12-12T10:00:07Z' });
    expect(state.view?.header.playStartedAt).toBe('2026-12-12T10:00:07Z');
  });

  it('keeps room for the most lines any analysis had, two a row', () => {
    expect(lineSlots(view)).toBe(1);
    expect(lineSlots({ ...view, moves: [], analysis: null })).toBe(1);
    expect([1, 2, 3, 4, 5, 6, 7, 8].map(lineRows)).toEqual([1, 1, 2, 2, 3, 3, 4, 4]);
  });
});

describe('graphLimit', () => {
  const chart = (white: (number | null)[], black: (number | null)[] = []) => ({
    moves: white.map((_, index) => index + 1),
    white,
    black,
    whitePly: [],
    blackPly: [],
  });

  it('starts at 100 centipawns', () => {
    expect(graphLimit(chart([]))).toBe(100);
    expect(graphLimit(chart([null, 0, 30], [-50]))).toBe(100);
  });

  it('adds 100 once a point comes closer than 20 to the limit', () => {
    expect(graphLimit(chart([80]))).toBe(100);
    expect(graphLimit(chart([81]))).toBe(200);
    expect(graphLimit(chart([20], [-181]))).toBe(300);
    expect(graphLimit(chart([450]))).toBe(500);
  });

  it('stops at 1000, also for a mate', () => {
    expect(graphLimit(chart([975]))).toBe(1000);
    expect(graphLimit(chart([10_000]))).toBe(1000);
    expect(graphLimit(chart([], [-10_000]))).toBe(1000);
  });
});

describe('graphTicks', () => {
  it('lying, every 100 up to ±500, then every 200 from zero', () => {
    expect(graphTicks(100, false)).toEqual([-100, 0, 100]);
    expect(graphTicks(500, false)).toEqual([-500, -400, -300, -200, -100, 0, 100, 200, 300, 400, 500]);
    expect(graphTicks(700, false)).toEqual([-600, -400, -200, 0, 200, 400, 600]);
    expect(graphTicks(1000, false)).toEqual([-1000, -800, -600, -400, -200, 0, 200, 400, 600, 800, 1000]);
  });

  it('upright, the limits, their halves and zero', () => {
    expect(graphTicks(100, true)).toEqual([-100, -50, 0, 50, 100]);
    expect(graphTicks(700, true)).toEqual([-700, -350, 0, 350, 700]);
  });

  it('always has the zero line', () => {
    for (let limit = 100; limit <= 1000; limit += 100) {
      expect(graphTicks(limit, false)).toContain(0);
      expect(graphTicks(limit, true)).toContain(0);
    }
  });
});

describe('the eval bar', () => {
  it('follows the side to move, keeps the last score after a move and shows the result at the end', () => {
    // live: White to move with +0.30
    expect(shownEval(live)).toEqual({ share: expect.closeTo(0.5276, 3), text: '+0.30' });
    // after a move the new side to move has not reported yet: the last score, the analysis before it, stays
    const moved = reduce(live, { type: 'move', move: { ...move(3, 'g1f3', false), fen: 'x' } });
    expect(shownEval(moved)!.text).toBe('-0.20');
    // stepped back to ply 1: Black's analysis of the move played from there (10 cp from Black's view)
    expect(shownEval(reduce(live, { type: 'select', ply: 1 }))!.text).toBe('-0.20');
    // the start position: White's analysis of its first move
    expect(shownEval(reduce(live, { type: 'select', ply: 0 }))!.text).toBe('+0.10');
    const ended = reduce(live, {
      type: 'gameEnded',
      end: { result: '0-1', termination: 'normal', reason: 'checkmate', whiteMs: 10, blackMs: 20, endedAt: 'now' },
      at: 900,
    });
    expect(shownEval(ended)).toEqual({ share: 0, text: '0-1' });
  });
});
