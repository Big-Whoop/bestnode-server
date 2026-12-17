import { has, t } from './i18n';
import { bookPlies } from './openings';
import { reasonText } from './reason';
import { formatScore, graphValue, resultShare, whiteView, winShare } from './score';
import type { Analysis, AwayView, Clocks, Color, GameEnd, GameHeader, GameView, LoadView, MoveView, PonderView } from './types';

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
  | { type: 'load'; load: LoadView }
  | { type: 'held'; since: string | null }
  | { type: 'playStarted'; at: string }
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
    case 'load':
      return { ...state, view: { ...view, load: action.load } };
    case 'playStarted':
      return { ...state, view: { ...view, header: { ...view.header, playStartedAt: action.at } } };
    case 'held':
      return { ...state, view: { ...view, held: action.since ? { since: action.since } : null } };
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
          held: null,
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
 * The eval bar at the shown position (Peter 2026-12-17): the side to move's best score there; until it has one, the
 * last score before it, so the bar does not fall back to equality after each move; the result at the end of a
 * finished game. Null before the first score.
 */
export function shownEval(state: GameState): { share: number; text: string } | null {
  const view = state.view;
  if (!view) {
    return null;
  }
  const ply = shownPly(state);
  if (view.status !== 'running' && ply >= view.moves.length) {
    const share = resultShare(view.end?.result);
    if (share != null) {
      return { share, text: view.end!.result! };
    }
  }
  const analyses = [shownAnalysis(state), ...view.moves.slice(0, ply).reverse().map((move) => move.analysis ?? null)];
  for (const analysis of analyses) {
    const score = analysis?.lines[0]?.score;
    const share = score ? winShare(whiteView(score, analysis.color), analysis.color) : null;
    if (share != null) {
      return { share, text: formatScore(score, analysis!.color) };
    }
  }
  return null;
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
  // the graph starts at the first engine move: full moves made of book moves only are left out (F19)
  const skipped = Math.floor(bookPlies(view.moves) / 2);
  for (const move of view.moves) {
    if (move.book) {
      continue;
    }
    const index = Math.ceil(move.ply / 2) - 1 - skipped;
    while (chart.moves.length <= index) {
      chart.moves.push(skipped + chart.moves.length + 1);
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

/** The graph's first limit, its step and its last limit in centipawns (Peter, 2026-12-13). */
export const GRAPH_LIMIT_START = 100;
export const GRAPH_LIMIT_STEP = 100;
export const GRAPH_LIMIT_MAX = 1000;
/** How close a point may come to the limit before the graph adds a step. */
export const GRAPH_LIMIT_MARGIN = 20;

/**
 * How far the graph's axis reaches to either side: ±100 centipawns, and another 100 whenever a point comes
 * closer than 20 to the limit, up to ±1000, so that small swings are readable and big ones still fit.
 */
export function graphLimit(chart: ScoreChart): number {
  let largest = 0;
  for (const value of [...chart.white, ...chart.black]) {
    if (value != null) {
      largest = Math.max(largest, Math.abs(value));
    }
  }
  let limit = GRAPH_LIMIT_START;
  while (limit < GRAPH_LIMIT_MAX && limit - largest < GRAPH_LIMIT_MARGIN) {
    limit += GRAPH_LIMIT_STEP;
  }
  return limit;
}

/**
 * The graph's value ticks for a limit, ascending, always with the zero line. Lying, every 100 centipawns as
 * enginetournament's axis had, every 200 once the axis reaches beyond ±500, counted from zero (so ±700 and
 * ±900 end between two ticks). Upright there is room for five only: the limits, their halves and zero.
 */
export function graphTicks(limit: number, vertical: boolean): number[] {
  const step = vertical ? limit / 2 : limit > 500 ? 200 : 100;
  const ticks = [0];
  for (let value = step; value <= limit; value += step) {
    ticks.push(value);
    ticks.unshift(-value);
  }
  return ticks;
}

/** How many lines the engines' boxes keep room for: the most any analysis of the game had, at least one. */
export function lineSlots(view: GameView): number {
  let most = Math.max(1, view.analysis?.lines.length ?? 0, view.ponder?.analysis.lines.length ?? 0);
  for (const move of view.moves) {
    most = Math.max(most, move.analysis?.lines.length ?? 0);
  }
  return most;
}

/** The rows of an engine's box: two lines a row, so MultiPV 1 or 2 take one row, 3 or 4 two, and so on. */
export function lineRows(slots: number): number {
  return Math.max(1, Math.ceil(slots / 2));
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
  const why = end.reason ? ` (${reasonText(end.reason)})` : '';
  const termination = terminationText(end.termination);
  if (end.result) {
    return t('game.end.result', { result: end.result, termination }) + why;
  }
  return (end.interrupted ? t('game.end.interrupted') : t('game.end.notCounted', { termination })) + why;
}

/** A termination the server sends (`time forfeit`) in the chosen language; one it does not know as it came. */
export function terminationText(termination: string): string {
  const key = `termination.${termination}`;
  return has(key) ? t(key) : termination;
}


/** The standard start position's FEN. */
export const STANDARD_FEN = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

/** Whether a game starts from the standard position (move counters aside), or from a FEN of its own. */
export function isStandardStart(startFen: string): boolean {
  return startFen.trim().split(/\s+/).slice(0, 4).join(' ') === STANDARD_FEN.split(' ').slice(0, 4).join(' ');
}

/** A game's status in a word: Running, the result (½ for a draw), Interrupted or Not counted. */
export function statusText(view: Pick<GameView, 'status' | 'end'> & { held?: GameView['held'] }): string {
  if (view.status === 'running') {
    return view.held ? t('game.status.paused') : t('game.status.running');
  }
  const end = view.end;
  if (end?.result) {
    return end.result === '1/2-1/2' ? '½–½' : end.result.replace('-', '–');
  }
  return end?.interrupted ? t('game.status.interrupted') : t('game.status.notCounted');
}

/** The adjudication rules of F15, as the server's reasons start. */
const ADJUDICATION_RULES = ['draw rule', 'win rule', 'move limit'];


/**
 * Why a game ended, short: Mate, Stalemate, Clock, 50 moves, Repeated position, Insufficient material; for
 * anything else the server's reason (or its termination), capitalised. Empty while the game runs.
 */
export function endReason(end: GameEnd | null | undefined): string {
  if (!end) {
    return '';
  }
  if (end.termination === 'time forfeit') {
    return t('game.reason.clock');
  }
  // F16: "tablebase: KQvK, win for white" is "Tablebase KQvK"
  const table = /^tablebase: (\w+),/.exec(end.reason ?? '');
  if (table) {
    return t('game.reason.tablebase', { material: table[1] });
  }
  // F15: "draw rule: both engines within ±0.20 for 8 moves" is "Draw rule"
  const rule = ADJUDICATION_RULES.find((name) => end.reason?.startsWith(`${name}:`));
  if (rule) {
    return t(`game.reason.${rule as 'draw rule' | 'win rule' | 'move limit'}`);
  }
  const known = `game.reason.${end.reason}`;
  if (end.reason && has(known)) {
    return t(known);
  }
  const text = end.reason || end.termination;
  return text.charAt(0).toUpperCase() + text.slice(1);
}

/**
 * When a game's duration counts from: its first clock, not its assignment, so that waiting for the engines and the
 * followers does not count. A finished game stored before the first clock was kept counts from its assignment; a
 * running game whose clock has not started has no duration yet.
 */
export function durationStart(header: GameHeader, status: GameView['status']): number {
  if (header.playStartedAt) {
    return Date.parse(header.playStartedAt);
  }
  return status === 'running' ? NaN : Date.parse(header.startedAt);
}

/** How long a game took or, while it runs, has taken until `now` (ms since the epoch); null when unknown. */
export function gameDurationMs(view: Pick<GameView, 'header' | 'status' | 'end'>, now: number): number | null {
  const started = durationStart(view.header, view.status);
  const ended = view.status === 'running' ? now : Date.parse(view.end?.endedAt ?? '');
  return Number.isNaN(started) || Number.isNaN(ended) ? null : Math.max(0, ended - started);
}
