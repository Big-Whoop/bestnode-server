import { graphValue } from './score';
import type { Analysis, AwayView, Clocks, Color, GameEnd, GameView, MoveView, PonderView } from './types';

/** A game page's state: the game as the server sent it, when the clocks arrived, and what is shown. */
export interface GameState {
  view: GameView | null;
  /** When the current clocks arrived, by the browser's clock (ms). */
  clocksAt: number;
  /** The shown position, as the number of moves played; null follows the game. */
  selected: number | null;
  error: string | null;
}

export type GameAction =
  | { type: 'snapshot'; view: GameView; at: number }
  | { type: 'move'; move: MoveView }
  | { type: 'clocks'; clocks: Clocks; at: number }
  | { type: 'pv'; analysis: Analysis }
  | { type: 'ponder'; ponder: PonderView }
  | { type: 'gameEnded'; end: GameEnd; at: number }
  | { type: 'away'; away: AwayView }
  | { type: 'back'; color: Color }
  | { type: 'select'; ply: number | null }
  | { type: 'error'; message: string };

export const initialState: GameState = { view: null, clocksAt: 0, selected: null, error: null };

export function reduce(state: GameState, action: GameAction): GameState {
  switch (action.type) {
    case 'snapshot':
      return { ...state, view: action.view, clocksAt: action.at, error: null };
    case 'error':
      return { ...state, error: action.message };
    case 'select':
      return { ...state, selected: select(state, action.ply) };
    default:
      break;
  }
  const view = state.view;
  if (!view) {
    return state;
  }
  switch (action.type) {
    case 'move': {
      if (action.move.ply !== view.moves.length + 1) {
        return state;
      }
      const move: MoveView = { ...action.move, fen: undefined };
      return { ...state, view: { ...view, moves: [...view.moves, move], analysis: null, ponder: null } };
    }
    case 'clocks':
      return { ...state, view: { ...view, clocks: action.clocks }, clocksAt: action.at };
    case 'pv':
      if (view.status !== 'running' || action.analysis.ply !== view.moves.length) {
        return state;
      }
      return { ...state, view: { ...view, analysis: action.analysis } };
    case 'ponder':
      // The pondering side just moved; its analysis is of the position after its ponder move.
      if (view.status !== 'running' || action.ponder.analysis.ply !== view.moves.length + 1) {
        return state;
      }
      return { ...state, view: { ...view, ponder: action.ponder } };
    case 'away':
      if (view.status !== 'running') {
        return state;
      }
      return {
        ...state,
        view: { ...view, away: [...(view.away ?? []).filter((away) => away.color !== action.away.color), action.away] },
      };
    case 'back':
      return { ...state, view: { ...view, away: (view.away ?? []).filter((away) => away.color !== action.color) } };
    case 'gameEnded':
      return {
        ...state,
        clocksAt: action.at,
        view: {
          ...view,
          status: 'finished',
          end: action.end,
          analysis: null,
          ponder: null,
          away: [],
          clocks: {
            whiteMs: action.end.whiteMs ?? view.clocks.whiteMs,
            blackMs: action.end.blackMs ?? view.clocks.blackMs,
            running: null,
          },
        },
      };
  }
}

function select(state: GameState, ply: number | null): number | null {
  const view = state.view;
  if (ply == null || !view) {
    return null;
  }
  const clamped = Math.max(0, Math.min(view.moves.length, ply));
  return clamped === view.moves.length ? null : clamped;
}

/** The number of moves played before the shown position. */
export function shownPly(state: GameState): number {
  return state.selected ?? state.view?.moves.length ?? 0;
}

/** Whether the board follows the game. */
export function following(state: GameState): boolean {
  return state.selected == null;
}

/**
 * The analysis of the shown position: live while the board follows a running game, else the analysis of the
 * move that was played from it.
 */
export function shownAnalysis(state: GameState): Analysis | null {
  const view = state.view;
  if (!view) {
    return null;
  }
  const ply = shownPly(state);
  if (state.selected == null && view.status === 'running') {
    return view.analysis && view.analysis.ply === ply ? view.analysis : null;
  }
  return view.moves[ply]?.analysis ?? null;
}

/**
 * The analysis each engine shows in its panel: the side to move's live one, the other's of its last move; while
 * stepping through, both as they were at the shown position.
 */
export function panelAnalysis(state: GameState, color: 'white' | 'black'): Analysis | null {
  const view = state.view;
  if (!view) {
    return null;
  }
  const shown = shownAnalysis(state);
  if (shown && shown.color === color) {
    return shown;
  }
  const ply = shownPly(state);
  for (let index = ply - 1; index >= 0; index--) {
    const move = view.moves[index];
    if (move.color === color) {
      return move.analysis ?? null;
    }
  }
  return null;
}

/** A mate in the graph, as in enginetournament: ±10000 centipawns, far beyond the axis. */
export const GRAPH_MATE_CP = 10_000;

/**
 * The evaluation graph as enginetournament drew it: one point per full move and engine, the mover's
 * evaluation of its move from White's view in centipawns, with the ply each point stands for.
 */
export interface ScoreChart {
  moves: number[];
  white: (number | null)[];
  black: (number | null)[];
  whitePly: (number | null)[];
  blackPly: (number | null)[];
}

export function scoreChart(view: GameView): ScoreChart {
  const chart: ScoreChart = { moves: [], white: [], black: [], whitePly: [], blackPly: [] };
  for (const move of view.moves) {
    const index = Math.ceil(move.ply / 2) - 1;
    while (chart.moves.length <= index) {
      chart.moves.push(chart.moves.length + 1);
      chart.white.push(null);
      chart.black.push(null);
      chart.whitePly.push(null);
      chart.blackPly.push(null);
    }
    const best = move.analysis?.lines[0];
    const pawns = best ? graphValue(best.score, move.analysis!.color, GRAPH_MATE_CP / 100) : null;
    const value = pawns == null ? null : Math.round(pawns * 100);
    if (move.color === 'white') {
      chart.white[index] = value;
      chart.whitePly[index] = move.ply;
    } else {
      chart.black[index] = value;
      chart.blackPly[index] = move.ply;
    }
  }
  return chart;
}

/** How many lines an analysis panel keeps room for: the most any analysis of the game had, at least one. */
export function lineSlots(view: GameView): number {
  let most = Math.max(1, view.analysis?.lines.length ?? 0, view.ponder?.analysis.lines.length ?? 0);
  for (const move of view.moves) {
    most = Math.max(most, move.analysis?.lines.length ?? 0);
  }
  return most;
}

/** The ponder analysis to show in a side's panel: only while following a running game. */
export function shownPonder(state: GameState, color: 'white' | 'black'): PonderView | null {
  const ponder = state.view?.ponder;
  if (!ponder || state.selected != null || state.view?.status !== 'running' || ponder.color !== color) {
    return null;
  }
  return ponder;
}

/** How a game ended, in words: the result, "Interrupted" or "Not counted", with how and why. */
export function endText(end: GameEnd | null | undefined): string {
  if (!end) {
    return '';
  }
  const why = end.reason ? ` (${end.reason})` : '';
  if (end.result) {
    return `${end.result} · ${end.termination}${why}`;
  }
  return end.interrupted ? `Interrupted${why}` : `Not counted · ${end.termination}${why}`;
}

/** The milliseconds left until the game stops waiting for an away side, never below 0. */
export function awayLeftMs(away: AwayView, now: number): number {
  return Math.max(0, Date.parse(away.until) - now);
}
