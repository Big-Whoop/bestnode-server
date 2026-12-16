import { describe, expect, it } from 'vitest';
import {
  failedSide,
  progressOf,
  playsInRounds,
  liveGameOf,
  allowedActions,
  deleteQuestion,
  formatPoints,
  limitsText,
  gameResult,
  labelOf,
  initialTournamentState,
  reduceTournament,
  rounds,
  shownRounds,
  whyNotEnter,
  wayIn,
  emptySlotsOf,
  freeOpenSlots,
  userOf,
  type TournamentState,
} from './tournamentState';
import type { ClientView, EngineView, Pairing, TournamentSettings, TournamentView } from './types';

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
    visibility: 'public',
    slots: [],
    openSlots: 3,
    startFens: [],
  },
  requests: [],
  status: 'registering',
  createdAt: '2026-12-12T10:00:00Z',
  entries: [{ id: 'a/sf', client: 'a', engine: 'sf', number: 1, status: 'active', connected: true }],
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

const engine = (changes: Partial<EngineView> = {}): EngineView => ({
  name: 'sf',
  idName: 'Stockfish',
  multiPvMax: 500,
  ponder: true,
  ...changes,
});

const client = (name: string, changes: Partial<ClientView> = {}): ClientView => ({
  name,
  connected: true,
  limits: { threads: 2, memoryMb: 1000, autoJoinPercent: 50 },
  engines: [engine()],
  ...changes,
});

const loaded: TournamentState = reduceTournament(initialTournamentState, { type: 'snapshot', view });

describe('tournament state', () => {
  it('applies entries, settings, status, pairings, games and standings in version order', () => {
    let state = reduceTournament(loaded, {
      type: 'entry',
      version: 4,
      entry: { id: 'b/sf', client: 'b', engine: 'sf', number: 2, status: 'active', connected: true },
    });
    expect(state.view!.entries.map((entry) => entry.id)).toEqual(['a/sf', 'b/sf']);

    state = reduceTournament(state, {
      type: 'entry',
      version: 5,
      entry: { id: 'a/sf', client: 'a', engine: 'sf', number: 1, status: 'removed', withdrawnReason: 'engine changed', connected: true },
    });
    expect(state.view!.entries.map((entry) => entry.id)).toEqual(['b/sf']);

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
          { place: 1, shared: false, entrant: 'a/sf', points: 1, sonnebornBerger: 0, wins: 1, played: 1, withdrawn: false },
        ],
        crosstable: [],
      },
    });
    expect(state.view!.games[1].outcome).toBe('1-0');
    expect(state.view!.standings.standings[0].entrant).toBe('a/sf');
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

  it('lets owners delete before the start and admins always, and says what goes', () => {
    expect(deleteQuestion(view, true, false)).toBe('Delete Cup? This cannot be undone.');
    expect(deleteQuestion(view, false, false)).toBeNull();
    const running: TournamentView = {
      ...view,
      status: 'running',
      startedAt: '2026-12-12T11:00:00Z',
      games: [game(1, 1, 'played', '1-0'), game(1, 2, 'playing'), game(2, 1, 'pending')],
    };
    expect(deleteQuestion(running, true, false)).toBeNull();
    expect(deleteQuestion(running, false, true)).toBe(
      'Delete Cup while it runs? Its running game is stopped. It is gone with its 1 played game. This cannot be undone.',
    );
    expect(deleteQuestion({ ...running, games: [game(1, 1, 'pending')] }, false, true)).toBe(
      'Delete Cup while it runs? This cannot be undone.',
    );
    const finished: TournamentView = { ...running, status: 'finished', games: [game(1, 1, 'played'), game(1, 2, 'played')] };
    expect(deleteQuestion(finished, true, true)).toBe('Delete Cup with its 2 played games? This cannot be undone.');
    // cancelled before its start (F34): still the owner's to delete
    expect(deleteQuestion({ ...view, status: 'cancelled' }, true, false)).toBe('Delete Cup? This cannot be undone.');
  });

  it('says why an engine of a client cannot enter', () => {
    const sf = engine();
    expect(whyNotEnter(client('b'), sf, view)).toBeNull();
    expect(whyNotEnter(client('a'), sf, view)).toBe('already entered');
    expect(whyNotEnter(client('b', { connected: false }), sf, view)).toBe('not connected');
    expect(whyNotEnter(client('b'), engine({ multiPvMax: 2 }), view)).toBe('lacks MultiPV ≥ 3');
    expect(whyNotEnter(client('b'), engine({ multiPvMax: null }), view)).toBe('lacks MultiPV');
    expect(whyNotEnter(client('b'), engine({ ponder: false }), view)).toBe('lacks Ponder');
    expect(whyNotEnter(client('b'), sf, { ...view, status: 'running' })).toBe('entries are closed');
  });

  it('finds the way in for a user: their empty slot, a free open slot, or asking', () => {
    const me = { username: 'bob', admin: false, yolo: false };
    const slotted: TournamentView = {
      ...view,
      settings: { ...view.settings, openSlots: 1, slots: [{ id: 's1', user: 'bob' }, { id: 's2', engine: { client: 'alice/box', engine: 'sf' } }] },
      entries: [{ id: 'alice/box/sf', client: 'alice/box', engine: 'sf', number: 1, status: 'active', connected: true, slot: 's2' }],
    };
    expect(wayIn(slotted, null)).toEqual({ kind: 'none', reason: 'sign in to enter' });
    expect(wayIn(slotted, me)).toEqual({ kind: 'enter', slot: 's1' });
    const filled = {
      ...slotted,
      entries: [...slotted.entries, { id: 'bob/pc/sf', client: 'bob/pc', engine: 'sf', number: 2, status: 'active' as const, connected: true, slot: 's1' }],
    };
    expect(emptySlotsOf(filled, 'bob')).toEqual([]);
    expect(wayIn(filled, me)).toEqual({ kind: 'enter', slot: 'open' });
    const open = {
      ...filled,
      entries: [...filled.entries, { id: 'bob/pc/lc0', client: 'bob/pc', engine: 'lc0', number: 3, status: 'active' as const, connected: true, slot: 'open' }],
    };
    expect(freeOpenSlots(open)).toBe(0);
    // bob has an entry and the tournament has open slots: he joins as filler (F30), without open slots he asks
    expect(wayIn(open, me)).toEqual({ kind: 'filler' });
    expect(wayIn({ ...open, settings: { ...open.settings, openSlots: 0 } }, me)).toEqual({ kind: 'ask' });
    expect(wayIn(open, { ...me, username: 'carol' })).toEqual({ kind: 'none', reason: 'no open slot is free' });
    expect(wayIn({ ...slotted, settings: { ...slotted.settings, openSlots: 0 } }, { ...me, username: 'carol' })).toEqual({
      kind: 'none',
      reason: 'no open slot is free',
    });
    expect(wayIn(slotted, { username: 'yolo', admin: true, yolo: true })).toEqual({ kind: 'enter', slot: 's1' });
    expect(wayIn({ ...slotted, status: 'running' }, me)).toEqual({ kind: 'none', reason: 'entries are closed' });
    expect(userOf('bob/pc')).toBe('bob');
  });

  it('lets a second engine of a client enter only when one game per entry fits its limits (F22)', () => {
    const footprint = { threads: 1, memoryMb: 400 };
    const lc0 = engine({ name: 'lc0', idName: 'Lc0', footprint });
    const plain = { ...view, settings: { ...view.settings, ponder: false } };
    const withEngines = (limits: ClientView['limits']) =>
      client('a', { limits, engines: [engine({ name: 'sf', footprint }), lc0] });
    expect(whyNotEnter(withEngines({ threads: 2, memoryMb: 1000, autoJoinPercent: 50 }), lc0, plain)).toBeNull();
    expect(whyNotEnter(withEngines({ threads: 1, memoryMb: 1000, autoJoinPercent: 50 }), lc0, plain)).toBe(
      'a cannot carry one more game per entry: its limits are 1 thread, 1000 MB, auto-join 50 %',
    );
    expect(whyNotEnter(withEngines({ threads: 4, memoryMb: 700, autoJoinPercent: 50 }), lc0, plain)).toContain('cannot carry');
    expect(whyNotEnter(client('a', { limits: null }), lc0, plain)).toBe('has not reported its engines yet');
    expect(limitsText({ threads: 16, memoryMb: 65536, autoJoinPercent: 25 })).toBe('16 threads, 64.0 GB, auto-join 25 %');
  });

  it('shows results, rounds and points', () => {
    expect(gameResult(game(1, 1, 'played', '1/2-1/2'))).toBe('½-½');
    expect(gameResult(game(1, 1, 'forfeit', '1-0'))).toBe('+/−');
    expect(gameResult(game(1, 1, 'forfeit', '0-0'))).toBe('−/−');
    expect(gameResult(game(1, 1, 'pending'))).toBe('');
    expect(rounds([game(2, 1, 'pending'), game(1, 2, 'pending'), game(1, 1, 'pending')]).map((r) => r.round)).toEqual([1, 2]);
    // seven entries: one sits out each round, twice in a double round robin
    const bye = { ...game(1, 1, 'bye'), white: 'c', black: null };
    const first = rounds([bye, { ...bye, game: 2 }, game(1, 2, 'pending'), { ...game(1, 2, 'pending'), game: 2 }])[0];
    expect(first.games.map(labelOf)).toEqual(['1.2.1', '1.2.2']);
    expect(first.sittingOut).toEqual(['c']);
    expect(rounds([game(1, 1, 'pending')])[0].sittingOut).toEqual([]);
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

  it('counts completed, running and pending games by round and in all, byes left out (F11)', () => {
    // Peter's example: eight entries, rounds 2, 4 and 5 running at once.
    const games: Pairing[] = [];
    const statuses: Record<number, Pairing['status'][]> = {
      1: ['played', 'played', 'forfeit', 'played'],
      2: ['playing', 'pending', 'played', 'pending'],
      3: ['pending', 'pending', 'pending', 'pending'],
      4: ['pending', 'pending', 'playing', 'playing'],
      5: ['pending', 'pending', 'pending', 'playing'],
      6: ['pending', 'pending', 'pending', 'pending'],
      7: ['pending', 'pending', 'played', 'pending'],
    };
    for (const [round, list] of Object.entries(statuses)) {
      list.forEach((status) => games.push(game(Number(round), status, 'a', 'b')));
    }
    const settings = { roundMode: 'available-opponents' } as TournamentSettings;
    const available = progressOf({ games, settings, status: 'running' });
    expect(available.total).toEqual({ completed: 6, failed: 0, running: 4, pending: 18 });
    expect(available.rounds[1]).toEqual({ round: 2, completed: 1, failed: 0, running: 1, pending: 2 });
    expect(available.released).toBeNull();

    const byRound = progressOf({
      games: [game(1, 'played', 'a', 'b'), game(1, 'bye', 'c', ''), game(2, 'playing', 'a', 'c'), game(2, 'interrupted', 'b', 'd'), game(3, 'pending', 'a', 'd')],
      settings: { ...settings, roundMode: 'round-by-round' },
      status: 'running',
    });
    expect(byRound.rounds[0]).toEqual({ round: 1, completed: 1, failed: 0, running: 0, pending: 0 });
    expect(byRound.released).toEqual({ round: 2, completed: 0, failed: 0, running: 1, pending: 1 });
    expect(progressOf({ games, settings: { ...settings, roundMode: null }, status: 'running' }).released).toBeNull();
  });

  it('counts a game an engine failed in apart and names the engine that failed (Peter, 2026-12-14)', () => {
    const ended = (outcome: Pairing['outcome'], termination: string, status: Pairing['status'] = 'played'): Pairing => ({
      ...game(1, status, 'a', 'b', 'g'),
      outcome,
      termination,
    });
    expect(failedSide(ended('1-0', 'rules infraction'))).toBe('black');
    expect(failedSide(ended('0-1', 'abandoned'))).toBe('white');
    expect(failedSide(ended('1-0', 'normal'))).toBeNull();
    expect(failedSide(ended('1-0', 'adjudication'))).toBeNull();
    // a flag that fell is a chess result
    expect(failedSide(ended('0-1', 'time forfeit'))).toBeNull();
    // a game against a withdrawn entry, and one the server interrupted, are no engine's failure
    expect(failedSide(ended('1-0', 'abandoned', 'forfeit'))).toBeNull();
    expect(failedSide(ended(null, 'abandoned', 'interrupted'))).toBeNull();

    const progress = progressOf({
      games: [ended('1-0', 'normal'), ended('0-1', 'rules infraction'), { ...ended('1-0', 'abandoned'), round: 2 }, game(2, 'playing', 'a', 'b')],
      settings: { roundMode: 'available-opponents' } as TournamentSettings,
      status: 'running',
    });
    expect(progress.total).toEqual({ completed: 1, failed: 2, running: 1, pending: 0 });
    expect(progress.rounds[1]).toEqual({ round: 2, completed: 0, failed: 1, running: 1, pending: 0 });
  });

  it('finds the game an entry is playing now', () => {
    const games = [game(1, 'played', 'a', 'b', 'g1'), game(2, 'playing', 'b', 'c', 'g2')];
    expect(liveGameOf(games, 'c')).toBe('g2');
    expect(liveGameOf(games, 'a')).toBeNull();
  });
});

describe('interrupted pairings', () => {
  const resume = { fen: START, whiteMs: 30_000, blackMs: 20_000, by: null, reason: 'the server restarted', ready: true };
  const interrupted: Pairing = { ...game(2, 1, 'interrupted'), gameId: 'part', resume };

  it('words a game the server interrupted, which continues by itself', () => {
    expect(gameResult(interrupted)).toBe('interrupted');
  });
});

describe('shownRounds', () => {
  const played = (round: number, board: number, gameId: string): Pairing => ({ ...game(round, board, 'played', '1-0'), gameId });
  const playing = (round: number, board: number, gameId: string): Pairing => ({ ...game(round, board, 'playing'), gameId });
  const list = rounds([
    played(1, 1, 'g1'),
    played(1, 2, 'g2'),
    playing(2, 1, 'g3'),
    played(2, 2, 'g4'),
    game(2, 3, 'pending'),
    { ...game(2, 4, 'bye'), white: 'e', black: null },
    played(3, 1, 'g5'),
    game(4, 1, 'pending'),
    playing(9, 1, 'g9'),
  ]);

  it('shows every round of a tournament that does not run', () => {
    expect(shownRounds(list, false, 'g3', true)).toBe(list);
  });

  it('shows only the rounds with a game being played while it runs', () => {
    expect(shownRounds(list, true, undefined, false).map((round) => round.round)).toEqual([2, 9]);
    expect(shownRounds(list, true, undefined, false)[0].games.map(labelOf)).toEqual(['2.1.1', '2.2.1', '2.3.1']);
    expect(shownRounds(list, true, undefined, false)[0].sittingOut).toEqual(['e']);
  });

  it('keeps the round of the game on screen after it ended', () => {
    expect(shownRounds(list, true, 'g5', false).map((round) => round.round)).toEqual([2, 3, 9]);
  });

  it('shows only the games being played and the game on screen with the toggle', () => {
    const shown = shownRounds(list, true, 'g4', true);
    expect(shown.map((round) => round.round)).toEqual([2, 9]);
    expect(shown[0].games.map(labelOf)).toEqual(['2.1.1', '2.2.1']);
    expect(shown[0].sittingOut).toEqual([]);
  });

  it('shows nothing while no game is being played', () => {
    expect(shownRounds(rounds([played(1, 1, 'g1'), game(2, 1, 'pending')]), true, undefined, true)).toEqual([]);
  });
});

describe('plays in rounds', () => {
  it('is true round by round and in a Swiss, false with available opponents', () => {
    expect(playsInRounds({ settings: { ...view.settings, roundMode: 'round-by-round' } })).toBe(true);
    expect(playsInRounds({ settings: { ...view.settings, format: 'swiss', roundMode: 'available-opponents' } })).toBe(true);
    expect(playsInRounds({ settings: { ...view.settings, roundMode: 'available-opponents' } })).toBe(false);
    expect(playsInRounds({ settings: { ...view.settings, roundMode: undefined } })).toBe(false);
  });
});
