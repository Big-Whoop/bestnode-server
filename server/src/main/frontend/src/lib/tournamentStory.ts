import type { Pairing, Standing, TournamentView } from './types';

/** A game's result for one side: won, drawn or lost. */
export type FormResult = 'W' | 'D' | 'L';

const decided = (pairing: Pairing): boolean =>
  pairing.outcome != null && (pairing.status === 'played' || pairing.status === 'forfeit') && pairing.white != null && pairing.black != null;

const byOrder = (a: Pairing, b: Pairing) => a.round - b.round || a.board - b.board || a.game - b.game;

/** The points `entrant` got from a decided pairing it played in. */
function pointsOf(pairing: Pairing, entrant: string): number {
  const white = pairing.white === entrant;
  switch (pairing.outcome) {
    case '1-0':
      return white ? 1 : 0;
    case '0-1':
      return white ? 0 : 1;
    case '1/2-1/2':
      return 0.5;
    default:
      return 0;
  }
}

/** The last `count` results of an entrant, oldest first, in the order of the rounds and boards. */
export function formOf(view: Pick<TournamentView, 'games'>, entrant: string, count = 6): FormResult[] {
  return view.games
    .filter((pairing) => decided(pairing) && (pairing.white === entrant || pairing.black === entrant))
    .sort(byOrder)
    .slice(-count)
    .map((pairing) => {
      const points = pointsOf(pairing, entrant);
      return points === 1 ? 'W' : points === 0.5 ? 'D' : 'L';
    });
}

/** Places by points alone, shared places counting as the best of them: 1 + the entries with more points. */
function placesOf(points: Map<string, number>): Map<string, number> {
  const all = [...points.values()];
  return new Map([...points].map(([entrant, own]) => [entrant, 1 + all.filter((other) => other > own).length]));
}

/** The points of an entrant's byes in a round (F36): one per bye pairing in its first round with a bye, none later. */
function byePoints(games: Pairing[], entrant: string, round: number): number {
  const byes = games.filter((pairing) => pairing.status === 'bye' && (pairing.white === entrant || pairing.black === entrant));
  const first = Math.min(...byes.map((pairing) => pairing.round));
  return first === round ? byes.filter((pairing) => pairing.round === round).length : 0;
}

/**
 * How many places each entry gained (positive) or lost with the latest round that has a result (a bye counts), by
 * points alone, within its own table (a gauntlet's challengers and field apart); empty before a second round has a
 * result. Withdrawn entries are left out.
 */
export function movementOf(view: Pick<TournamentView, 'games' | 'standings'>): { round: number; moves: Map<string, number> } {
  const games = view.games.filter(decided);
  const rounds = new Set([...games, ...view.games.filter((pairing) => pairing.status === 'bye')].map((pairing) => pairing.round));
  if (rounds.size < 2) {
    return { round: 0, moves: new Map() };
  }
  const round = Math.max(...rounds);
  const standings = view.standings.standings.filter((standing) => !standing.withdrawn);
  const moves = new Map<string, number>();
  for (const group of new Set(standings.map((standing) => standing.group ?? null))) {
    const table = standings.filter((standing) => (standing.group ?? null) === group);
    const now = new Map(table.map((standing) => [standing.entrant, standing.points]));
    const before = new Map(
      table.map((standing) => [
        standing.entrant,
        standing.points -
          byePoints(view.games, standing.entrant, round) -
          games
            .filter((pairing) => pairing.round === round && (pairing.white === standing.entrant || pairing.black === standing.entrant))
            .reduce((sum, pairing) => sum + pointsOf(pairing, standing.entrant), 0),
      ]),
    );
    const placesBefore = placesOf(before);
    for (const [entrant, place] of placesOf(now)) {
      moves.set(entrant, placesBefore.get(entrant)! - place);
    }
  }
  return { round, moves };
}

/** The top three of the standings once a game has counted, while running or finished; else none. */
export function podiumOf(view: Pick<TournamentView, 'status' | 'standings'>): Standing[] {
  const standings = view.standings.standings.filter((standing) => !standing.withdrawn && standing.group !== 'field');
  if ((view.status !== 'running' && view.status !== 'finished') || standings.length < 3 || standings.every((standing) => standing.played === 0)) {
    return [];
  }
  return standings.slice(0, 3);
}

/** The latest decided games, latest round and board first. */
export function latestPairings(view: Pick<TournamentView, 'games'>, count = 5): Pairing[] {
  return view.games
    .filter((pairing) => decided(pairing) && pairing.status === 'played')
    .sort((a, b) => byOrder(b, a))
    .slice(0, count);
}
