import { describe, expect, it } from 'vitest';
import { formOf, latestPairings, movementOf, podiumOf } from './tournamentStory';
import type { Outcome, Pairing, TournamentView } from './types';

const game = (round: number, board: number, white: string, black: string, outcome: Outcome | null, status: Pairing['status'] = 'played'): Pairing =>
  ({ round, board, game: 1, white, black, outcome, status }) as Pairing;

const standing = (entrant: string, points: number, played = 2, extra = {}) => ({ entrant, points, played, withdrawn: false, ...extra });

describe('the tournament page', () => {
  const games = [
    game(1, 1, 'a', 'b', '1-0'),
    game(1, 2, 'c', 'd', '1/2-1/2'),
    game(2, 1, 'b', 'c', '1-0'),
    game(2, 2, 'd', 'a', '0-1', 'forfeit'),
    game(3, 1, 'a', 'c', null, 'playing'),
  ];

  it("shows an entry's last results in round order, forfeits included, running games not", () => {
    expect(formOf({ games }, 'a')).toEqual(['W', 'W']);
    expect(formOf({ games }, 'c')).toEqual(['D', 'L']);
    expect(formOf({ games }, 'b', 1)).toEqual(['W']);
  });

  it('counts the places gained with the latest round by points, and nothing after one round', () => {
    // after round 1: a 1, c ½, d ½, b 0; after round 2: a 2, b 1, c ½, d ½
    const standings = { standings: [standing('a', 2), standing('b', 1), standing('c', 0.5), standing('d', 0.5)] } as TournamentView['standings'];
    const { round, moves } = movementOf({ games, standings });
    expect(round).toBe(2);
    expect(Object.fromEntries(moves)).toEqual({ a: 0, b: 2, c: -1, d: -1 });
    expect(movementOf({ games: games.slice(0, 2), standings }).moves.size).toBe(0);
  });

  it('puts three entries on the podium once a game counted, never the field of a gauntlet', () => {
    const standings = { standings: [standing('a', 2), standing('b', 1), standing('c', 0.5), standing('d', 0.5)] } as TournamentView['standings'];
    expect(podiumOf({ status: 'running', standings }).map((s) => s.entrant)).toEqual(['a', 'b', 'c']);
    expect(podiumOf({ status: 'registering', standings })).toEqual([]);
    const none = { standings: standings.standings.map((s) => ({ ...s, played: 0 })) } as TournamentView['standings'];
    expect(podiumOf({ status: 'running', standings: none })).toEqual([]);
    const gauntlet = { standings: standings.standings.map((s, i) => ({ ...s, group: i === 0 ? 'challenger' : 'field' })) } as TournamentView['standings'];
    expect(podiumOf({ status: 'running', standings: gauntlet })).toEqual([]);
  });

  it('lists the latest played games, latest round first', () => {
    expect(latestPairings({ games }).map((g) => `${g.round}.${g.board}`)).toEqual(['2.1', '1.2', '1.1']);
  });
});
