import type { Pairing, TournamentView } from './types';

/** The 97.5 % quantile of the standard normal distribution. */
const Z95 = 1.959963984540054;

/** The fewest complete pairs for pentanomial statistics. */
const MIN_PAIRS = 2;

/** The error function, to about 1e-7 (Abramowitz and Stegun 7.1.26), as the server's ratings use it. */
export function erf(x: number): number {
  const sign = Math.sign(x);
  const a = Math.abs(x);
  const t = 1 / (1 + 0.3275911 * a);
  const y = 1 - ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-a * a);
  return sign * y;
}

/** The standard normal distribution function. */
export function phi(x: number): number {
  return 0.5 * (1 + erf(x / Math.SQRT2));
}

/** The Elo difference of a score from 0 to 1: −∞ at 0, +∞ at 1. */
export function eloOf(score: number): number {
  if (score <= 0) return -Infinity;
  if (score >= 1) return Infinity;
  return 0 - 400 * Math.log10(1 / score - 1);
}

/** Two entries' games against each other, from the first entry's view, as fastchess prints them (F18). */
export interface HeadToHead {
  games: number;
  wins: number;
  draws: number;
  losses: number;
  /** The first entry's score, 0 to 1. */
  score: number;
  drawRatio: number;
  model: 'trinomial' | 'pentanomial';
  /** With `pentanomial`: complete pairs with pair scores 0, ¼, ½, ¾ and 1. */
  pairs: [number, number, number, number, number] | null;
  /** With `pentanomial`: one counted game is left out (also of the counts) because its pair's second game is not played yet. */
  waiting: boolean;
  /** The Elo difference; ±Infinity at a score of 0 or 1. */
  elo: number;
  /** Half the width of the 95 % interval; Infinity when a bound leaves (0, 1) or the results have no spread. */
  error: number;
  /** Likelihood that the first entry is stronger; null where it is not defined. */
  los: number | null;
}

const finished = new Set(['1-0', '0-1', '1/2-1/2']);

/** Whether a game counts: played to a result on the board (forfeits, byes and aborted games do not). */
export function counted(game: Pairing): boolean {
  return game.status === 'played' && game.outcome != null && finished.has(game.outcome) && !!game.white && !!game.black;
}

/** The first entry's score in a counted game, in half points. */
function halvesOf(game: Pairing, entrant: string): number {
  const white = game.outcome === '1-0' ? 2 : game.outcome === '0-1' ? 0 : 1;
  return game.white === entrant ? white : 2 - white;
}

/** A pair's second game is still to come: pending, being played or interrupted. */
function open(game: Pairing): boolean {
  return game.status === 'pending' || game.status === 'playing' || game.status === 'interrupted';
}

/** The head-to-head of `a` against `b` from a tournament's games; null before their first counted game. */
export function headToHead(games: Pairing[], a: string, b: string): HeadToHead | null {
  const between = games.filter(
    (game) => (game.white === a && game.black === b) || (game.white === b && game.black === a),
  );
  const all = between.filter(counted);
  if (all.length === 0) return null;

  const encounters = new Map<string, Pairing[]>();
  for (const game of between) {
    const key = `${game.round}.${game.board}`;
    encounters.set(key, [...(encounters.get(key) ?? []), game]);
  }
  const pairs: [number, number, number, number, number] = [0, 0, 0, 0, 0];
  let complete = 0;
  let unpaired = 0;
  let waiting: Pairing | null = null;
  let waitingGames = 0;
  for (const encounter of encounters.values()) {
    const countedHere = encounter.filter(counted);
    if (countedHere.length === 2) {
      pairs[countedHere.reduce((sum, game) => sum + halvesOf(game, a), 0)]++;
      complete++;
    } else if (countedHere.length === 1 && encounter.length === 2 && encounter.some(open)) {
      waiting = countedHere[0];
      waitingGames++;
    } else {
      unpaired += countedHere.length;
    }
  }
  // Pentanomial needs at least two pairs: one pair has no spread to estimate the interval from.
  const pentanomial = complete >= MIN_PAIRS && unpaired === 0 && waitingGames <= 1;
  // A game waiting for its pair is left out of everything, counts included, so that score and Elo agree.
  const played = pentanomial && waiting ? all.filter((game) => game !== waiting) : all;
  let wins = 0;
  let draws = 0;
  let losses = 0;
  for (const game of played) {
    const halves = halvesOf(game, a);
    if (halves === 2) wins++;
    else if (halves === 1) draws++;
    else losses++;
  }
  const n = played.length;
  const score = (wins + draws / 2) / n;
  const drawRatio = draws / n;

  let se: number;
  let los: number | null;
  let model: HeadToHead['model'];
  let pairScore = score;
  if (pentanomial) {
    model = 'pentanomial';
    pairScore = pairs.reduce((sum, count, k) => sum + count * (k / 4), 0) / complete;
    const variance = pairs.reduce((sum, count, k) => sum + count * (k / 4 - pairScore) ** 2, 0) / complete;
    se = Math.sqrt(variance / complete);
    los = se > 0 ? phi((pairScore - 0.5) / se) : null;
  } else {
    model = 'trinomial';
    const variance = (wins * (1 - score) ** 2 + draws * (0.5 - score) ** 2 + losses * score ** 2) / n;
    se = Math.sqrt(variance / n);
    los = wins + losses > 0 ? 0.5 * (1 + erf((wins - losses) / Math.sqrt(2 * (wins + losses)))) : null;
  }
  const low = pairScore - Z95 * se;
  const high = pairScore + Z95 * se;
  // No spread (one pair, or only draws) says nothing about the interval: unbounded rather than ±0.
  const error = se === 0 || low <= 0 || high >= 1 ? Infinity : (eloOf(high) - eloOf(low)) / 2;
  return {
    games: n,
    wins,
    draws,
    losses,
    score,
    drawRatio,
    model,
    pairs: model === 'pentanomial' ? pairs : null,
    waiting: pentanomial && waiting != null,
    elo: eloOf(pairScore),
    error,
    los,
  };
}

/** An Elo value with its sign and `digits` decimals; ±∞ for infinite ones. */
export function formatElo(value: number, digits = 0): string {
  if (value === Infinity) return '+∞';
  if (value === -Infinity) return '−∞';
  const rounded = Number(value.toFixed(digits));
  const text = Math.abs(rounded).toFixed(digits);
  return rounded > 0 ? `+${text}` : rounded < 0 ? `−${text}` : text;
}

/** An interval's half-width: `±48.5`, or `±∞`. */
export function formatError(value: number, digits = 0): string {
  return value === Infinity ? '±∞' : `±${value.toFixed(digits)}`;
}

/** A likelihood as a percentage: `92.1 %`, or `—`. */
export function formatPercent(value: number | null | undefined, digits = 0): string {
  return value == null ? '—' : `${(value * 100).toFixed(digits)} %`;
}

/** The entrants to compare: in standings order once there are standings, else in entry order. */
export function comparable(view: TournamentView): string[] {
  return view.standings.standings.length > 0 ? view.standings.standings.map((standing) => standing.entrant) : view.entries.map((entry) => entry.id);
}

/** The two entrants of a match, a tournament of exactly two entries with a counted game; else null. */
export function matchOf(view: TournamentView): [string, string] | null {
  const entrants = comparable(view);
  return entrants.length === 2 && headToHead(view.games, entrants[0], entrants[1]) ? [entrants[0], entrants[1]] : null;
}
