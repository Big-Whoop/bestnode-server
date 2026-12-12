import { describe, expect, it } from 'vitest';
import {
  currentRound,
  liveGameOf,
  allowedActions,
  formatPoints,
  gameResult,
  initialTournamentState,
  reduceTournament,
  rounds,
  whyNotEnter,
  type TournamentState,
} from './tournamentState';
import type { ClientView, Pairing, TournamentView } from './types';

const START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

const view: TournamentView = {
  id: 't1',
  version: 3,
  settings: {
    name: 'Cup',
    format: 'round-robin',
    initialMs: 60_000,
    incrementMs: 1_000,
    multiPv: 3,
    ponder: true,
    access: 'closed',
    allowedClients: ['a', 'b', 'c'],
    maxEntrants: 3,
    absentTimeoutMs: 600_000,
    startFens: [],
  },
  status: 'registering',
  createdAt: '2026-12-12T10:00:00Z',
  entries: [{ client: 'a', number: 1, status: 'active', connected: true }],
  games: [],
  standings: { standings: [], crosstable: [] },
};

const game = (round: number, board: number, status: Pairing['status'], outcome?: Pairing['outcome']): Pairing => ({
  round,
  board,
  game: 1,
  white: 'a',
  black: 'b',
  startFen: START,
  status,
  outcome,
});

const client = (name: string, changes: Partial<ClientView> = {}): ClientView => ({
  name,
  signIn: 'token',
  connected: true,
  engine: 'sf',
  engineIdName: 'Stockfish',
  multiPvMax: 500,
  ponder: true,
  ...changes,
});

const loaded: TournamentState = reduceTournament(initialTournamentState, { type: 'snapshot', view });

describe('tournament state', () => {
  it('applies entries, settings, status, pairings, games and standings in version order', () => {
    let state = reduceTournament(loaded, {
      type: 'entry',
      version: 4,
      entry: { client: 'b', number: 2, status: 'active', connected: true },
    });
    expect(state.view!.entries.map((entry) => entry.client)).toEqual(['a', 'b']);

    state = reduceTournament(state, {
      type: 'entry',
      version: 5,
      entry: { client: 'a', number: 1, status: 'removed', withdrawnReason: 'engine changed', connected: true },
    });
    expect(state.view!.entries.map((entry) => entry.client)).toEqual(['b']);

    state = reduceTournament(state, { type: 'settings', version: 6, settings: { ...view.settings, name: 'Cup 2' } });
    expect(state.view!.settings.name).toBe('Cup 2');

    state = reduceTournament(state, { type: 'status', version: 7, status: { status: 'running', startedAt: 'x' } });
    expect(state.view!.status).toBe('running');

    state = reduceTournament(state, { type: 'pairing', version: 8, games: [game(1, 1, 'pending'), game(1, 2, 'pending')] });
    state = reduceTournament(state, { type: 'gameStarted', version: 9, game: { ...game(1, 2, 'playing'), gameId: 'g' } });
    expect(state.view!.games.map((g) => g.status)).toEqual(['pending', 'playing']);

    state = reduceTournament(state, { type: 'result', version: 10, game: game(1, 2, 'played', '1-0') });
    state = reduceTournament(state, {
      type: 'standings',
      version: 11,
      standings: {
        standings: [
          { place: 1, shared: false, client: 'a', points: 1, sonnebornBerger: 0, wins: 1, played: 1, withdrawn: false },
        ],
        crosstable: [],
      },
    });
    expect(state.view!.games[1].outcome).toBe('1-0');
    expect(state.view!.standings.standings[0].client).toBe('a');
    expect(state.view!.version).toBe(11);
  });

  it('ignores events the snapshot already contains and remembers a deletion', () => {
    const stale = reduceTournament(loaded, { type: 'settings', version: 3, settings: { ...view.settings, name: 'old' } });
    expect(stale).toBe(loaded);
    expect(reduceTournament(loaded, { type: 'deleted' }).deleted).toBe(true);
  });

  it('allows the actions of each status', () => {
    expect(allowedActions('registering', 1)).not.toContain('start');
    expect(allowedActions('registering', 2)).toEqual(['enter', 'remove', 'edit', 'delete', 'start']);
    expect(allowedActions('running', 4)).toEqual(['withdraw', 'cancel']);
    expect(allowedActions('finished', 4)).toEqual([]);
    expect(allowedActions('cancelled', 4)).toEqual([]);
  });

  it('says why a client cannot enter', () => {
    expect(whyNotEnter(client('b'), view)).toBeNull();
    expect(whyNotEnter(client('a'), view)).toBe('already entered');
    expect(whyNotEnter(client('b', { connected: false }), view)).toBe('not connected');
    expect(whyNotEnter(client('b', { engine: null }), view)).toBe('has not reported its engine yet');
    expect(whyNotEnter(client('x'), view)).toBe('not allowed in this closed tournament');
    expect(whyNotEnter(client('b', { multiPvMax: 2 }), view)).toBe('lacks MultiPV ≥ 3');
    expect(whyNotEnter(client('b', { multiPvMax: null }), view)).toBe('lacks MultiPV');
    expect(whyNotEnter(client('b', { ponder: false }), view)).toBe('lacks Ponder');
    const full = { ...view, entries: [...view.entries, { client: 'c', number: 2, status: 'active' as const, connected: true }, { client: 'd', number: 3, status: 'active' as const, connected: true }] };
    expect(whyNotEnter(client('b'), full)).toBe('the tournament is full');
    expect(whyNotEnter(client('b'), { ...view, status: 'running' })).toBe('entries are closed');
  });

  it('shows results, rounds and points', () => {
    expect(gameResult(game(1, 1, 'played', '1/2-1/2'))).toBe('1/2-1/2');
    expect(gameResult(game(1, 1, 'forfeit', '1-0'))).toBe('+/−');
    expect(gameResult(game(1, 1, 'forfeit', '0-0'))).toBe('−/−');
    expect(gameResult(game(1, 1, 'pending'))).toBe('');
    expect(rounds([game(2, 1, 'pending'), game(1, 2, 'pending'), game(1, 1, 'pending')]).map((r) => r.round)).toEqual([1, 2]);
    const secondBye = { ...game(1, 1, 'bye'), game: 2 };
    expect(rounds([game(1, 1, 'bye'), secondBye, game(1, 2, 'pending'), { ...game(1, 2, 'pending'), game: 2 }])[0].games).toHaveLength(3);
    expect(formatPoints(1.5)).toBe('1½');
    expect(formatPoints(0.5)).toBe('½');
    expect(formatPoints(2)).toBe('2');
  });
});

describe('live tournament on the game page', () => {
  const game = (round: number, status: Pairing['status'], white: string, black: string, gameId: string | null = null): Pairing => ({
    round,
    board: 1,
    game: 1,
    white,
    black,
    startFen: 'startpos',
    status,
    gameId,
  });

  it('finds the round being played and how many there are', () => {
    expect(currentRound([])).toBeNull();
    expect(currentRound([game(1, 'played', 'a', 'b'), game(2, 'playing', 'b', 'c'), game(3, 'pending', 'c', 'a')])).toEqual({ round: 2, of: 3 });
    expect(currentRound([game(1, 'played', 'a', 'b'), game(2, 'played', 'b', 'c')])).toEqual({ round: 2, of: 2 });
  });

  it('finds the game an entry is playing now', () => {
    const games = [game(1, 'played', 'a', 'b', 'g1'), game(2, 'playing', 'b', 'c', 'g2')];
    expect(liveGameOf(games, 'c')).toBe('g2');
    expect(liveGameOf(games, 'a')).toBeNull();
  });
});
