import { t } from './i18n';
import type { Adjudication, Color, MoveView } from './types';

/**
 * The adjudication rules of F15 (ADR 0027), as the server's `Adjudicator` applies them: the same definitions, checked
 * against the server by the shared cases in `server/src/test/resources/adjudication-cases.json`.
 */

/** What a mate score counts as: beyond every centipawn value a rule accepts. */
export const MATE = 1_000_000;

/** One move of a game, as the rules see it. */
export interface Ply {
  /** The side that moved. */
  color: Color;
  /** The full-move number of the position before the move. */
  move: number;
  /** The mover's score at its bestmove in centipawns from its own view, ±MATE for a mate, null without one. */
  score: number | null;
  /** Neither a capture nor a pawn move (a Chess960 castle, king onto its own rook, is quiet). */
  quiet: boolean;
}

export interface Verdict {
  result: '1-0' | '0-1' | '1/2-1/2';
  reason: string;
}

/** The mover's score of a move as the rules count it. */
export function moveScore(move: Pick<MoveView, 'analysis'>): number | null {
  const score = move.analysis?.lines[0]?.score;
  if (!score) {
    return null;
  }
  if (score.mate != null) {
    return score.mate > 0 ? MATE : -MATE;
  }
  return score.cp ?? null;
}

/** The half-move clock of a FEN, 0 when it has none. */
function halfMoves(fen: string): number {
  return Number.parseInt(fen.trim().split(/\s+/)[4] ?? '0', 10) || 0;
}

/** The full-move number of a FEN. */
function fullMove(fen: string): number {
  return Number.parseInt(fen.trim().split(/\s+/)[5] ?? '1', 10) || 1;
}

/**
 * The plies of a game: `fens[p]` is the position after p moves (fens[0] the start), so that a move is quiet when the
 * half-move clock of the position after it did not start again.
 */
export function pliesOf(moves: Pick<MoveView, 'color' | 'analysis'>[], fens: string[]): Ply[] {
  const plies: Ply[] = [];
  for (let i = 0; i < moves.length && i + 1 < fens.length; i++) {
    plies.push({
      color: moves[i].color,
      move: fullMove(fens[i]),
      score: moveScore(moves[i]),
      quiet: halfMoves(fens[i + 1]) > 0,
    });
  }
  return plies;
}

function other(color: Color): Color {
  return color === 'white' ? 'black' : 'white';
}

/** How many of the last plies of `color` in a row have a score that passes `test`, at most `limit`. */
function runOf(plies: Ply[], color: Color, limit: number, test: (score: number) => boolean): number {
  let found = 0;
  for (let i = plies.length - 1; i >= 0 && found < limit; i--) {
    const ply = plies[i];
    if (ply.color !== color) {
      continue;
    }
    if (ply.score == null || !test(ply.score)) {
      break;
    }
    found++;
  }
  return found;
}

/** How many plies at the end are level (and quiet, if the rule asks). */
function levelPlies(plies: Ply[], withinCp: number, quietOnly: boolean): number {
  let found = 0;
  for (let i = plies.length - 1; i >= 0; i--) {
    const ply = plies[i];
    if (ply.score == null || Math.abs(ply.score) > withinCp || (quietOnly && !ply.quiet)) {
      break;
    }
    found++;
  }
  return found;
}

/** Centipawns as pawns with two decimals. */
export function pawns(cp: number): string {
  return (cp / 100).toFixed(2);
}

function movesText(count: number): string {
  return count === 1 ? '1 move' : `${count} moves`;
}

/** Whether the rules end the game after its last ply: the win rule first, then the draw rule, then the limit. */
export function verdict(rules: Adjudication | null | undefined, plies: Ply[]): Verdict | null {
  if (!rules || plies.length === 0) {
    return null;
  }
  const last = plies[plies.length - 1];
  const win = rules.win;
  if (win) {
    for (const loser of [last.color, other(last.color)]) {
      const lost = runOf(plies, loser, win.moves, (score) => score <= -win.atLeastCp) === win.moves;
      const agreed =
        !win.bothAgree || runOf(plies, other(loser), win.moves, (score) => score >= win.atLeastCp) === win.moves;
      if (lost && agreed) {
        const agree = win.bothAgree ? `, ${other(loser)}'s at +${pawns(win.atLeastCp)} or better` : '';
        return {
          result: loser === 'white' ? '0-1' : '1-0',
          reason: `win rule: ${loser}'s engine at −${pawns(win.atLeastCp)} or worse for ${movesText(win.moves)}${agree}`,
        };
      }
    }
  }
  const draw = rules.draw;
  if (draw && last.move >= draw.fromMove && levelPlies(plies, draw.withinCp, draw.quietOnly) >= 2 * draw.moves) {
    const quiet = draw.quietOnly ? ', without captures or pawn moves' : '';
    return {
      result: '1/2-1/2',
      reason: `draw rule: both engines within ±${pawns(draw.withinCp)} for ${movesText(draw.moves)}${quiet}`,
    };
  }
  if (rules.maxMoves != null && last.color === 'black' && last.move >= rules.maxMoves) {
    return { result: '1/2-1/2', reason: `move limit: ${rules.maxMoves} moves` };
  }
  return null;
}

/** How far each rule has got in a position, for the game page's info box. */
export interface Progress {
  /** Moves of each engine in a row within the draw window, at most the rule's count. */
  draw?: { count: number; of: number };
  /** The side on its way to a win by the win rule, and how many moves of the run it has. */
  win?: { winner: Color | null; count: number; of: number };
  /** The move number of the last move played, against the limit. */
  moves?: { number: number; of: number };
  /** Full moves on the 50-move rule's count. */
  fifty: number;
}

/** The progress of the rules after `plies`, in a position whose FEN is `fen`. */
export function progress(rules: Adjudication | null | undefined, plies: Ply[], fen: string): Progress {
  const result: Progress = { fifty: Math.floor(halfMoves(fen) / 2) };
  if (rules?.draw) {
    const level = levelPlies(plies, rules.draw.withinCp, rules.draw.quietOnly);
    result.draw = { count: Math.min(Math.floor(level / 2), rules.draw.moves), of: rules.draw.moves };
  }
  const win = rules?.win;
  if (win) {
    let best: { winner: Color | null; count: number } = { winner: null, count: 0 };
    for (const loser of ['white', 'black'] as Color[]) {
      const lost = runOf(plies, loser, win.moves, (score) => score <= -win.atLeastCp);
      const count = win.bothAgree
        ? Math.min(lost, runOf(plies, other(loser), win.moves, (score) => score >= win.atLeastCp))
        : lost;
      if (count > best.count) {
        best = { winner: other(loser), count };
      }
    }
    result.win = { ...best, of: win.moves };
  }
  if (rules?.maxMoves != null) {
    const number = plies.length > 0 ? plies[plies.length - 1].move : fullMove(fen) - 1;
    result.moves = { number: Math.max(number, 0), of: rules.maxMoves };
  }
  return result;
}

/** "3 moves" in the chosen language, for texts shown to the user. */
export function movesShown(count: number): string {
  return t('common.moves', { count });
}

/** The rules that are on, one line each, for the tournament page. */
export function rulesText(rules: Adjudication | null | undefined): string[] {
  const lines: string[] = [];
  if (rules?.draw) {
    const { fromMove, moves, withinCp, quietOnly } = rules.draw;
    const params = { fromMove: String(fromMove), moves: movesShown(moves), pawns: pawns(withinCp) };
    lines.push(t(quietOnly ? 'adjudication.rules.drawQuiet' : 'adjudication.rules.draw', params));
  }
  if (rules?.win) {
    const { moves, atLeastCp, bothAgree } = rules.win;
    const params = { moves: movesShown(moves), pawns: pawns(atLeastCp) };
    lines.push(t(bothAgree ? 'adjudication.rules.winAgree' : 'adjudication.rules.winLoser', params));
  }
  if (rules?.maxMoves != null) {
    lines.push(t('adjudication.rules.maxMoves', { count: String(rules.maxMoves) }));
  }
  if (rules?.tablebase) {
    const { maxPieces, results, ignore50 } = rules.tablebase;
    const ends = t(`adjudication.ends.${results ?? 'all'}`);
    lines.push(t(ignore50 ? 'adjudication.rules.tablebase50' : 'adjudication.rules.tablebase', { pieces: maxPieces, ends }));
  }
  return lines;
}

/**
 * The warning for a tournament whose tablebase rule asks for more pieces than the server has now (F16): its games
 * play on and are adjudicated with the tables there are, or not at all; null when nothing is missing or the site is
 * not known yet.
 */
export function tablebaseWarning(rules: Adjudication | null | undefined, serverPieces: number | null | undefined): string | null {
  const wanted = rules?.tablebase?.maxPieces;
  if (wanted == null || serverPieces == null || serverPieces >= wanted) {
    return null;
  }
  return serverPieces === 0
    ? t('adjudication.tablebaseNone')
    : t('adjudication.tablebaseFewer', { pieces: serverPieces, more: serverPieces + 1 });
}
