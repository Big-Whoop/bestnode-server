import { describe, expect, it } from 'vitest';
import {
  ALL_STATUSES,
  ENDED_KEPT_MS,
  NO_FILTERS,
  allowed,
  chipsOf,
  defaultSettings,
  storageKey,
  storedSettings,
  formatEval,
  whiteShare,
  endedOnTiles,
  heldOrder,
  kept,
  matches,
  moveNumber,
  nextOrder,
  parseSettings,
  reduceBoards,
  roundMatches,
  sortBoards,
  sortValue,
  type BoardFilters,
  type BoardView,
  type Received,
} from './boards';

function board(id: string, change: Partial<BoardView> = {}): BoardView {
  return {
    id,
    tournamentId: 't1',
    tournament: 'Sunday Blitz',
    round: '1.1.1',
    variant: 'standard',
    opening: null,
    timeControl: { initialMs: 60_000, incrementMs: 1_000 },
    startedAt: '2026-12-14T10:00:00Z',
    white: { client: 'peter/ryzen', engine: 'sf', displayName: 'Stockfish 17.1', elo: 100, eloError: 30, load: 2 },
    black: { client: 'anna/nuc', engine: 'int', displayName: 'Integral 8', elo: 20, eloError: 30, load: 1 },
    fen: 'rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1',
    lastMove: 'e2e4',
    moves: 1,
    clocks: { whiteMs: 59_000, blackMs: 60_000, running: 'black' },
    lines: [],
    eval: { cp: 30 },
    state: 'playing',
    end: null,
    ...change,
  };
}

const entry = (b: BoardView, receivedAt = 0, endedAt: number | null = null): Received => ({ board: b, receivedAt, endedAt });

const filters = (change: Partial<BoardFilters>): BoardFilters => ({ ...NO_FILTERS, ...change });

const pass = (b: BoardView, f: Partial<BoardFilters>, now = 0) => matches(b, filters(f), 0, now);

describe('the grid', () => {
  it('allows at most 5 columns and 3 rows, so 15 boards', () => {
    expect(allowed(5, 3)).toBe(true);
    expect(allowed(4, 3)).toBe(true);
    expect(allowed(1, 1)).toBe(true);
    expect(allowed(3, 4)).toBe(false);
    expect(allowed(1, 4)).toBe(false);
    expect(allowed(6, 1)).toBe(false);
    expect(allowed(0, 2)).toBe(false);
    expect(allowed(2.5, 2)).toBe(false);
    const all = [1, 2, 3, 4, 5, 6].flatMap((c) => [1, 2, 3, 4].map((r) => [c, r])).filter(([c, r]) => allowed(c, r));
    // every cell of the 5 × 3 picker
    expect(all).toHaveLength(15);
  });
});

describe('filters', () => {
  it('lets every board through without a filter', () => {
    expect(pass(board('a'), {})).toBe(true);
  });

  it('filters by tournament, round part by part, engine on either side, user and machine', () => {
    const b = board('a', { round: '4.12.1' });
    expect(pass(b, { tournaments: ['t1'] })).toBe(true);
    expect(pass(b, { tournaments: ['t2'] })).toBe(false);
    expect(roundMatches('4.12.1', '4')).toBe(true);
    expect(roundMatches('4.12.1', '4.12')).toBe(true);
    expect(roundMatches('4.12.1', '4.1')).toBe(false);
    expect(roundMatches('14.1.1', '4')).toBe(false);
    expect(pass(b, { round: '4.1' })).toBe(false);
    expect(pass(b, { engines: ['Integral 8'] })).toBe(true);
    expect(pass(b, { engines: ['Integral 8', 'Berserk 14'] })).toBe(true);
    expect(pass(b, { engines: ['Berserk 14'] })).toBe(false);
    expect(pass(b, { user: 'anna' })).toBe(true);
    expect(pass(b, { user: 'bob' })).toBe(false);
    expect(pass(b, { client: 'peter/ryzen' })).toBe(true);
    expect(pass(b, { client: 'peter/llmb' })).toBe(false);
  });

  it('filters by variant, opening or book and time control', () => {
    const b = board('a', { variant: 'chess960', opening: { book: 'UHO 2024', number: 7, name: 'Sicilian, Najdorf' } });
    expect(pass(b, { variant: 'chess960' })).toBe(true);
    expect(pass(b, { variant: 'standard' })).toBe(false);
    expect(pass(b, { opening: 'najdorf' })).toBe(true);
    expect(pass(b, { opening: 'uho' })).toBe(true);
    expect(pass(b, { opening: 'french' })).toBe(false);
    expect(pass(board('b'), { opening: 'sicilian' })).toBe(false);
    expect(pass(b, { timeControl: '60+1' })).toBe(true);
    expect(pass(b, { timeControl: '10+0.1' })).toBe(false);
  });

  it('filters by eval from White’s view, mates as infinity and no score as no match', () => {
    expect(pass(board('a', { eval: { cp: 30 } }), { evalFrom: 0, evalTo: 0.5 })).toBe(true);
    expect(pass(board('a', { eval: { cp: -180 } }), { evalFrom: -1 })).toBe(false);
    expect(pass(board('a', { eval: { mate: 3 } }), { evalFrom: 5 })).toBe(true);
    expect(pass(board('a', { eval: { mate: -3 } }), { evalTo: -5 })).toBe(true);
    expect(pass(board('a', { eval: null }), { evalFrom: -10 })).toBe(false);
  });

  it('filters by move number from the FEN, time left of the side to move, Elo of both and load of either', () => {
    const b = board('a', { fen: '8/8/4k3/3p4/3K4/8/4P3/8 w - - 0 60', clocks: { whiteMs: 9_000, blackMs: 5_000, running: 'white' } });
    expect(moveNumber(b)).toBe(60);
    expect(pass(b, { moveFrom: 20 })).toBe(true);
    expect(pass(b, { moveTo: 59 })).toBe(false);
    expect(pass(b, { timeLeftUnder: 10 })).toBe(true);
    // the running clock counts down from the moment the board arrived
    expect(matches(b, filters({ timeLeftUnder: 8 }), 0, 0)).toBe(false);
    expect(matches(b, filters({ timeLeftUnder: 8 }), 0, 1_500)).toBe(true);
    expect(pass(b, { eloAtLeast: 20 })).toBe(true);
    expect(pass(b, { eloAtLeast: 50 })).toBe(false);
    expect(pass(board('c', { black: { client: 'x/y', engine: 'e', elo: null } }), { eloAtLeast: -1000 })).toBe(false);
    expect(pass(b, { loadAtLeast: 2 })).toBe(true);
    expect(pass(b, { loadAtLeast: 3 })).toBe(false);
  });

  it('filters by status, and keeps an ended game whatever the status', () => {
    expect(pass(board('a', { state: 'waiting' }), { status: ['playing'] })).toBe(false);
    expect(pass(board('a', { state: 'waiting' }), { status: ['playing', 'waiting'] })).toBe(true);
    expect(pass(board('a', { state: 'ended' }), { status: [] })).toBe(true);
  });

  it('combines filters with and', () => {
    const b = board('a');
    expect(pass(b, { engines: ['Integral 8'], user: 'peter' })).toBe(true);
    expect(pass(b, { engines: ['Integral 8'], user: 'bob' })).toBe(false);
  });

  it('shows each active filter as a chip that removes it', () => {
    const active = filters({ tournaments: ['t1'], engines: ['Integral 8'], moveFrom: 20, status: ['playing'] });
    const chips = chipsOf(active, () => 'Sunday Blitz');
    expect(chips.map((chip) => chip.label)).toEqual(['Sunday Blitz', 'Integral 8', 'Move ≥ 20', 'Status: playing']);
    expect(chips[0].without.tournaments).toEqual([]);
    expect(chips[3].without.status).toEqual(ALL_STATUSES);
    expect(chipsOf(NO_FILTERS, () => '')).toEqual([]);
  });
});

describe('sorts', () => {
  const ids = (entries: Received[]) => entries.map((e) => e.board.id);
  const a = entry(board('a', { round: '2.1.1', eval: { cp: 10 }, moves: 40, fen: '8/8/8/8/8/8/8/8 w - - 0 21', clocks: { whiteMs: 5_000, blackMs: 1, running: 'white' } }));
  const b = entry(
    board('b', {
      round: '1.10.1',
      eval: { cp: -250 },
      startedAt: '2026-12-14T11:00:00Z',
      fen: '8/8/8/8/8/8/8/8 b - - 0 50',
      white: { client: 'w/x', engine: 'e', elo: 300, load: 4 },
      black: { client: 'b/x', engine: 'e', elo: 290, load: 1 },
    }),
  );
  const c = entry(board('c', { round: '1.2.1', eval: { mate: -4 }, clocks: { whiteMs: 1, blackMs: 30_000, running: 'black' } }));

  it('orders by tournament, then round, encounter and game by default', () => {
    expect(ids(sortBoards([a, b, c], 'order', false, 0))).toEqual(['c', 'b', 'a']);
  });

  it('orders by each key, with ties in the default order', () => {
    expect(ids(sortBoards([a, b, c], 'newest', false, 0))).toEqual(['b', 'c', 'a']);
    expect(ids(sortBoards([a, b, c], 'time', false, 0))).toEqual(['a', 'c', 'b']);
    expect(ids(sortBoards([a, b, c], 'decided', false, 0))).toEqual(['c', 'b', 'a']);
    expect(ids(sortBoards([a, b, c], 'balanced', false, 0))).toEqual(['a', 'b', 'c']);
    expect(ids(sortBoards([a, b, c], 'moves', false, 0))).toEqual(['b', 'a', 'c']);
    expect(ids(sortBoards([a, b, c], 'strongest', false, 0))).toEqual(['b', 'c', 'a']);
    expect(ids(sortBoards([a, b, c], 'closest', false, 0))).toEqual(['b', 'c', 'a']);
    expect(ids(sortBoards([a, b, c], 'load', false, 0))).toEqual(['b', 'c', 'a']);
  });

  it('reverses the order', () => {
    expect(ids(sortBoards([a, b, c], 'decided', true, 0))).toEqual(['a', 'b', 'c']);
  });

  it('puts boards without the value last', () => {
    const none = entry(board('n', { round: '0.1.1', eval: null }));
    expect(ids(sortBoards([none, a], 'decided', false, 0))).toEqual(['a', 'n']);
  });

  it('captions a board with the value it is sorted by', () => {
    const clock = (ms: number) => `${ms}ms`;
    expect(sortValue(b, 'decided', 0, clock)).toBe('−2.50');
    expect(sortValue(c, 'balanced', 0, clock)).toBe('−#4');
    expect(sortValue(a, 'time', 0, clock)).toBe('5000ms');
    expect(sortValue(b, 'moves', 0, clock)).toBe('move 50');
    expect(sortValue(b, 'strongest', 0, clock)).toBe('Elo 295');
    expect(sortValue(b, 'load', 0, clock)).toBe('×4');
    expect(sortValue(b, 'order', 0, clock)).toBe('');
    expect(formatEval(board('z', { eval: { cp: 0 } }))).toBe('0.00');
  });

  it('fills the eval bar by the winning chance, White from the left', () => {
    expect(whiteShare(board('z', { eval: null }))).toBeNull();
    expect(whiteShare(board('z', { eval: { cp: 0 } }))).toBe(0.5);
    expect(whiteShare(board('z', { eval: { cp: 100 } }))).toBeCloseTo(0.591, 3);
    expect(whiteShare(board('z', { eval: { cp: -100 } }))).toBeCloseTo(0.409, 3);
    expect(whiteShare(board('z', { eval: { cp: 1000 } }))).toBeGreaterThan(0.97);
    expect(whiteShare(board('z', { eval: { mate: 3 } }))).toBe(1);
    expect(whiteShare(board('z', { eval: { mate: -2 } }))).toBe(0);
  });

  it('shows the result on the eval bar of an ended game, and a mated side to move as lost', () => {
    expect(whiteShare(board('z', { state: 'ended', end: { result: '0-1' } }))).toBe(0);
    expect(whiteShare(board('z', { state: 'ended', end: { result: '1/2-1/2' } }))).toBe(0.5);
    expect(whiteShare(board('z', { state: 'ended', end: { result: null } }))).toBeNull();
    expect(whiteShare(board('z', { eval: { mate: 0 }, clocks: { whiteMs: 1, blackMs: 1, running: 'black' } }))).toBe(1);
  });
});

describe('the order on screen', () => {
  it('settles to the sort, otherwise keeps places and adds new boards at the end', () => {
    expect(nextOrder(['a', 'b'], ['b', 'a', 'c'], new Set(['a', 'b', 'c']), true)).toEqual(['b', 'a', 'c']);
    expect(nextOrder(['a', 'b'], ['b', 'a', 'c'], new Set(['a', 'b', 'c']), false)).toEqual(['a', 'b', 'c']);
    // a board that no longer matches keeps its place until the next sort; one that is gone leaves at once
    expect(nextOrder(['a', 'b', 'c'], ['c'], new Set(['a', 'c']), false)).toEqual(['a', 'c']);
  });

  it('holding, a game keeps its tile until it has left, and the next game in sort order takes that tile', () => {
    // three tiles; the sort changed but nothing on them moves, and d and e wait in sort order
    let order = heldOrder(['a', 'b', 'c'], ['e', 'd', 'c', 'b', 'a'], 3, false);
    expect(order).toEqual(['a', 'b', 'c', 'e', 'd']);
    // b has ended and left: the first waiting game takes its tile, the others stay where they are
    order = heldOrder(order, ['e', 'd', 'c', 'a'], 3, false);
    expect(order).toEqual(['a', 'e', 'c', 'd']);
    // f arrives and sorts first: it waits ahead of d, and takes the tile c leaves later
    order = heldOrder(order, ['f', 'e', 'd', 'c', 'a'], 3, false);
    expect(order).toEqual(['a', 'e', 'c', 'f', 'd']);
    order = heldOrder(order, ['f', 'e', 'd', 'a'], 3, false);
    expect(order).toEqual(['a', 'e', 'f', 'd']);
    // a game that no longer matches the filter frees its tile too; with nobody waiting the tile goes
    expect(heldOrder(['a', 'e', 'f'], ['a', 'f'], 3, false)).toEqual(['a', 'f']);
    // a changed filter or sort starts again from the sort
    expect(heldOrder(['a', 'b'], ['b', 'a'], 3, true)).toEqual(['b', 'a']);
  });

  it('leaves an ended game on its held tile while no game waits for one', () => {
    // b has ended and left, nobody waits: b keeps its tile, c stays where it is
    let order = heldOrder(['a', 'b', 'c'], ['a', 'c'], 3, false, new Set(['b']));
    expect(order).toEqual(['a', 'b', 'c']);
    // d starts: it takes b's tile
    order = heldOrder(order, ['d', 'a', 'c'], 3, false, new Set(['b']));
    expect(order).toEqual(['a', 'd', 'c']);
    // an ended game not on a tile does not come back, and a changed filter or sort starts again from the sort
    expect(heldOrder(['a', 'c', 'x'], ['a', 'c'], 2, false, new Set(['x']))).toEqual(['a', 'c']);
    expect(heldOrder(['a', 'b', 'c'], ['a', 'c'], 3, true, new Set(['b']))).toEqual(['a', 'c']);
  });

  it('remembers the ended games on the tiles after they leave the stream', () => {
    const running = entry(board('a'), 0, null);
    const ended = entry(board('b', { state: 'ended' }), 0, 1_000);
    const gone = entry(board('c', { state: 'ended' }), 0, 2_000);
    const boards = new Map([['a', running], ['b', ended], ['d', entry(board('d', { state: 'ended' }), 0, 3_000)]]);
    const remembered = endedOnTiles(['a', 'b', 'c', 'd'], 3, boards, new Map([['c', gone]]));
    expect([...remembered.keys()]).toEqual(['b', 'c']);
    expect(remembered.get('c')).toBe(gone);
  });

  it('keeps an ended game for 10 s', () => {
    expect(kept(entry(board('a'), 0, null), 1e9)).toBe(true);
    expect(kept(entry(board('a'), 0, 1_000), 1_000 + ENDED_KEPT_MS - 1)).toBe(true);
    expect(kept(entry(board('a'), 0, 1_000), 1_000 + ENDED_KEPT_MS)).toBe(false);
  });
});

describe('kept settings', () => {
  it('reads back what was stored', () => {
    const stored = { cols: 5, rows: 3, sort: 'time', reversed: true, filters: { ...NO_FILTERS, engines: ['Integral 8'], moveFrom: 20 }, folded: true, hold: true };
    const settings = parseSettings('games', JSON.stringify(stored));
    expect(settings).toEqual(stored);
  });

  it('falls back to the defaults for what is invalid', () => {
    expect(parseSettings('games', null)).toEqual(defaultSettings('games'));
    expect(parseSettings('games', 'not json')).toEqual(defaultSettings('games'));
    const settings = parseSettings('tournament', JSON.stringify({ cols: 3, rows: 4, sort: 'nonsense', filters: { tournaments: ['t1'], variant: 'crazy', status: ['playing', 'x'] } }));
    expect(settings.cols).toBe(4);
    expect(settings.rows).toBe(1);
    expect(settings.sort).toBe('order');
    expect(settings.filters.tournaments).toEqual([]);
    expect(settings.filters.variant).toBe('any');
    expect(settings.filters.status).toEqual(['playing']);
    expect(defaultSettings('games')).toMatchObject({ cols: 4, rows: 1 });
    expect(defaultSettings('tournament')).toMatchObject({ cols: 4, rows: 1 });
  });

  it('keeps settings stored before 4 × 1 became the default, without their grid', () => {
    const old = { cols: 3, rows: 2, sort: 'time', reversed: true, filters: { ...NO_FILTERS, engines: ['Integral 8'] }, folded: true };
    const store = new Map([['bestnode.boards.tournament', JSON.stringify(old)]]);
    const settings = parseSettings('tournament', storedSettings('tournament', (key) => store.get(key) ?? null));
    expect(settings).toMatchObject({ cols: 4, rows: 1, sort: 'time', reversed: true, folded: true });
    expect(settings.filters.engines).toEqual(['Integral 8']);
    store.set(storageKey('tournament'), JSON.stringify({ ...old, cols: 2, rows: 2 }));
    expect(parseSettings('tournament', storedSettings('tournament', (key) => store.get(key) ?? null))).toMatchObject({ cols: 2, rows: 2 });
    expect(storedSettings('games', () => null)).toBeNull();
  });
});

describe('the stream state', () => {
  it('takes a snapshot, boards and removals, and remembers when a board ended', () => {
    let state = reduceBoards({ boards: new Map(), loaded: false, error: null }, { type: 'snapshot', boards: [board('a'), board('b')], at: 5 });
    expect([...state.boards.keys()]).toEqual(['a', 'b']);
    expect(state.loaded).toBe(true);
    state = reduceBoards(state, { type: 'board', board: board('a', { state: 'ended' }), at: 10 });
    state = reduceBoards(state, { type: 'board', board: board('a', { state: 'ended' }), at: 20 });
    expect(state.boards.get('a')?.endedAt).toBe(10);
    expect(state.boards.get('a')?.receivedAt).toBe(20);
    state = reduceBoards(state, { type: 'removed', id: 'b' });
    expect([...state.boards.keys()]).toEqual(['a']);
  });
});
