import type { Color, GameResult, Score } from './types';

/** A mate counts as more than any centipawn score; a shorter mate as more than a longer one. */
export const MATE_VALUE = 100_000;

/** The score from White's view; engines report it from the view of the side to move. */
export function whiteView(score: Score, mover: Color): Score {
  if (mover === 'white') {
    return score;
  }
  const bound = score.bound === 'lower' ? 'upper' : score.bound === 'upper' ? 'lower' : score.bound;
  return {
    cp: score.cp == null ? score.cp : -score.cp,
    mate: score.mate == null ? score.mate : -score.mate,
    bound,
    wdl: score.wdl ? { win: score.wdl.loss, draw: score.wdl.draw, loss: score.wdl.win } : score.wdl,
  };
}

/** A number to compare scores: centipawns, or ±MATE_VALUE less the moves to mate. */
export function numeric(score: Score): number {
  if (score.mate != null) {
    if (score.mate > 0) {
      return MATE_VALUE - score.mate;
    }
    return -MATE_VALUE - score.mate;
  }
  return score.cp ?? 0;
}

/** `+0.35`, `-1.20`, `0.00`, `#5`, `#-3`, with `≥` or `≤` for a bound; from White's view. */
export function formatScore(score: Score | null | undefined, mover: Color): string {
  if (!score || (score.cp == null && score.mate == null)) {
    return '';
  }
  const view = whiteView(score, mover);
  const mark = view.bound === 'lower' ? '≥' : view.bound === 'upper' ? '≤' : '';
  if (view.mate != null) {
    return `${mark}#${view.mate}`;
  }
  const pawns = (view.cp ?? 0) / 100;
  const text = pawns.toFixed(2);
  return mark + (pawns > 0 ? `+${text}` : text === '-0.00' ? '0.00' : text);
}

/** The score from White's view in pawns for the graph, clipped at ±limit; a mate sits at the edge. */
export function graphValue(score: Score | null | undefined, mover: Color, limit = 10): number | null {
  if (!score || (score.cp == null && score.mate == null)) {
    return null;
  }
  const view = whiteView(score, mover);
  if (view.mate != null) {
    return view.mate >= 0 ? limit : -limit;
  }
  return Math.max(-limit, Math.min(limit, (view.cp ?? 0) / 100));
}

/** `cp +25`, `cp -130`, `#5`, `#-3` from White's view, with `≥` or `≤` for a bound. */
export function formatCp(score: Score | null | undefined, mover: Color): string {
  if (!score || (score.cp == null && score.mate == null)) {
    return '';
  }
  const view = whiteView(score, mover);
  const mark = view.bound === 'lower' ? '≥' : view.bound === 'upper' ? '≤' : '';
  if (view.mate != null) {
    return `${mark}#${view.mate}`;
  }
  const cp = view.cp ?? 0;
  return `cp ${mark}${cp > 0 ? '+' : ''}${cp}`;
}

/** `wdl 4 992 4` from White's view, or empty without chances. */
export function formatWdl(score: Score | null | undefined, mover: Color): string {
  if (!score?.wdl) {
    return '';
  }
  const { win, draw, loss } = whiteView(score, mover).wdl!;
  return `wdl ${win} ${draw} ${loss}`;
}

/** `1.2k`, `3.4M`, `5.6G` or `–`. */
export function count(value: number | null | undefined): string {
  if (value == null) {
    return '–';
  }
  if (value >= 1_000_000_000) {
    return `${(value / 1_000_000_000).toFixed(1)}G`;
  }
  if (value >= 1_000_000) {
    return `${(value / 1_000_000).toFixed(1)}M`;
  }
  if (value >= 1_000) {
    return `${(value / 1_000).toFixed(1)}k`;
  }
  return String(value);
}

/**
 * White's share of an eval bar, 0 to 1, from a score from White's view: the score as a winning chance (Lichess's
 * curve), so the bar moves most near equality and fills slowly towards a won game; a mate fills it. `mate: 0` means the
 * side to move is mated, which only the mover tells. Null without a score.
 */
export function winShare(white: Score | null | undefined, mover: Color): number | null {
  if (!white) {
    return null;
  }
  if (white.mate != null) {
    return white.mate > 0 ? 1 : white.mate < 0 ? 0 : mover === 'white' ? 0 : 1;
  }
  if (white.cp == null) {
    return null;
  }
  return 1 / (1 + Math.exp(-0.00368208 * white.cp));
}

/** The bar's share for a result: 1-0 full White, ½ half, 0-1 none; null for a game that does not count. */
export function resultShare(result: GameResult | null | undefined): number | null {
  return result === '1-0' ? 1 : result === '0-1' ? 0 : result === '1/2-1/2' ? 0.5 : null;
}
