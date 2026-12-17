import { t } from './i18n';
import { formatPoints } from '@/lib/tournamentState';
import type { Pairing } from '@/lib/types';

/** One round of an entry in a Swiss's round-by-round table (F36). */
export interface SwissCell {
  round: number;
  /** `+12w`: the encounter's result (`+`, `=`, `−`, none while it runs), the opponent's seed, the colour of its first game. */
  text: string;
  /** The entry's points after the round, `(1½)`; null while the round is not done. */
  score: string | null;
  /** The opponent, or null for the bye. */
  opponent: string | null;
  /** The encounter's games still to be played or playing. */
  open: boolean;
}

const DONE = new Set(['played', 'forfeit']);

/** The half points a side scored in a finished game. */
function halves(game: Pairing, white: boolean): number {
  switch (game.outcome) {
    case '1-0':
      return white ? 2 : 0;
    case '0-1':
      return white ? 0 : 2;
    case '1/2-1/2':
      return 1;
    default:
      return 0;
  }
}

/**
 * An entry's rounds in a Swiss (F36), "R1 +12w (1) R2 =5b (1½)": each round's encounter with its result, the
 * opponent's seed and the colour of the first game, and the points after it. A bye scores a won encounter (`+` with
 * no opponent). `seedOf` gives an entrant's seed, or null before the start.
 */
export function swissCells(games: Pairing[], entrant: string, seedOf: (entrant: string) => number | null | undefined): SwissCell[] {
  const byRound = new Map<number, Pairing[]>();
  for (const game of games) {
    if (game.white === entrant || game.black === entrant) {
      byRound.set(game.round, [...(byRound.get(game.round) ?? []), game]);
    }
  }
  let total = 0;
  let behind = false;
  let hadBye = false;
  return [...byRound.entries()]
    .sort(([a], [b]) => a - b)
    .map(([round, list]) => {
      list.sort((a, b) => a.game - b.game);
      if (list.every((game) => game.status === 'bye')) {
        // only an entry's first bye scores, as the server counts it (F36); a later one, once all had one, scores nothing
        const scores = !hadBye;
        hadBye = true;
        total += scores ? 2 * list.length : 0;
        return { round, text: scores ? '+ bye' : '0 bye', score: behind ? null : `(${formatPoints(total / 2)})`, opponent: null, open: false };
      }
      const first = list[0];
      const opponent = (first.white === entrant ? first.black : first.white) ?? null;
      const mine = list.filter((game) => DONE.has(game.status)).reduce((sum, game) => sum + halves(game, game.white === entrant), 0);
      const theirs = list.filter((game) => DONE.has(game.status)).reduce((sum, game) => sum + halves(game, game.white !== entrant), 0);
      const open = list.some((game) => !DONE.has(game.status) && game.status !== 'aborted');
      total += mine;
      behind = behind || open;
      // a double forfeit (both withdrawn) is lost by both
      const bothLost = !open && mine === 0 && theirs === 0 && list.every((game) => game.status === 'forfeit' && game.outcome === '0-0');
      const sign = open ? '' : bothLost || mine < theirs ? '−' : mine > theirs ? '+' : '=';
      const seed = opponent ? seedOf(opponent) : null;
      return {
        round,
        text: `${sign}${seed ?? '?'}${first.white === entrant ? 'w' : 'b'}`,
        score: behind ? null : `(${formatPoints(total / 2)})`,
        opponent,
        open,
      };
    });
}

/** "7 rounds asked, 5 entries: 4 rounds" when a Swiss asked for more rounds than its entries allow (F36); else null. */
export function swissRoundsNote(asked: number | null | undefined, entries: number, rounds: number | undefined): string | null {
  return asked != null && rounds != null && rounds > 0 && rounds < asked ? t('swiss.roundsNote', { asked: String(asked), entries: String(entries), rounds: String(rounds) }) : null;
}
