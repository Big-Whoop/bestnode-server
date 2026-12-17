import { t } from './i18n';
import { shortForm } from './clock';
import { namedOf, ownerOf, shownNameOf } from './names';
import { MATE_VALUE } from './score';
import type { Clocks, Color, GameResult, Score, TimeControl } from './types';

/** The live boards (F26): running games as mini boards, their filters, sorts, order and kept settings. */

/** One side of a board. */
export interface BoardSide {
  client: string;
  engine: string;
  idName?: string | null;
  displayName?: string | null;
  /** The side's Elo estimate in its tournament now (F18). */
  elo?: number | null;
  eloError?: number | null;
  /** Engines the side's machine runs now (F20). */
  load?: number | null;
}

export interface BoardLine {
  rank: number;
  move: string;
  /** From the view of the side to move. */
  score?: Score | null;
}

export type BoardStateName = 'playing' | 'waiting' | 'paused' | 'ended';

/** A running game as the board stream sends it (`BoardView`). */
export interface BoardView {
  id: string;
  tournamentId?: string | null;
  tournament?: string | null;
  round: string;
  variant?: 'standard' | 'chess960' | null;
  opening?: { book: string; number: number; name?: string | null } | null;
  timeControl: TimeControl;
  /** Black's when time odds make it differ (F35). */
  blackTimeControl?: TimeControl | null;
  startedAt: string;
  white: BoardSide;
  black: BoardSide;
  fen: string;
  lastMove?: string | null;
  moves: number;
  clocks: Clocks;
  lines: BoardLine[];
  /** The side to move's best score, from White's view. */
  eval?: Score | null;
  state: BoardStateName;
  end?: { result?: GameResult | null; termination?: string | null; reason?: string | null } | null;
  /** White's and Black's Chess960 numbers of a DFRC start position, such as `518/312` (F39); absent for any other. */
  dfrc?: string | null;
}

/** A board with the moment its view arrived, for its clocks, and the moment it was first seen ended. */
export interface Received {
  board: BoardView;
  receivedAt: number;
  endedAt: number | null;
}

/** How long a finished game keeps its place, and how often the order settles (Peter, 2026-12-14). */
export const ENDED_KEPT_MS = 10_000;
export const SETTLE_MS = 10_000;

export const MAX_COLUMNS = 5;
export const MAX_ROWS = 3;
export const MAX_BOARDS = MAX_COLUMNS * MAX_ROWS;

/** A grid of columns × rows is allowed with at most 5 columns and 3 rows, so 15 boards at most (Peter 2026-12-17). */
export function allowed(cols: number, rows: number): boolean {
  return (
    Number.isInteger(cols) &&
    Number.isInteger(rows) &&
    cols >= 1 &&
    rows >= 1 &&
    cols <= MAX_COLUMNS &&
    rows <= MAX_ROWS &&
    cols * rows <= MAX_BOARDS
  );
}

// --- values of a board ---

/** The shown name of a side (F23). */
export function nameOf(side: BoardSide): string {
  return shownNameOf(namedOf(side));
}

/** The move number of the position: the FEN's sixth field. */
export function moveNumber(board: BoardView): number {
  const field = Number(board.fen.trim().split(/\s+/)[5]);
  return Number.isFinite(field) && field > 0 ? field : Math.floor(board.moves / 2) + 1;
}

/** The side to move: the running clock, else the FEN's second field. */
export function toMove(board: BoardView): Color {
  return board.clocks.running ?? (board.fen.trim().split(/\s+/)[1] === 'b' ? 'black' : 'white');
}

/** The time left of the side to move now, in ms. */
export function timeLeft(board: BoardView, receivedAt: number, now: number): number {
  const color = toMove(board);
  const ms = color === 'white' ? board.clocks.whiteMs : board.clocks.blackMs;
  return board.clocks.running === color ? Math.max(0, ms - Math.max(0, now - receivedAt)) : Math.max(0, ms);
}

/** The best score from White's view in pawns; a mate is ±Infinity; null without one. */
export function evalPawns(board: BoardView): number | null {
  const score = board.eval;
  if (!score) {
    return null;
  }
  if (score.mate != null) {
    return score.mate > 0 ? Infinity : score.mate < 0 ? -Infinity : 0;
  }
  return score.cp == null ? null : score.cp / 100;
}

/**
 * White's share of the eval bar, 0 to 1: the side to move's best score as a winning chance (Lichess's curve), so the
 * bar moves most near equality and fills slowly towards a won game; a mate fills it. An ended game shows its result.
 * Null while there is no score, as right after each move: the bar then keeps what it showed.
 */
export function whiteShare(board: BoardView): number | null {
  if (board.state === 'ended') {
    const result = board.end?.result;
    return result === '1-0' ? 1 : result === '0-1' ? 0 : result === '1/2-1/2' ? 0.5 : null;
  }
  const score = board.eval;
  if (score?.mate === 0) {
    // the side to move is mated; from White's view the sign of 0 is lost
    return toMove(board) === 'white' ? 0 : 1;
  }
  const pawns = evalPawns(board);
  if (pawns == null) {
    return null;
  }
  if (!Number.isFinite(pawns)) {
    return pawns > 0 ? 1 : 0;
  }
  return 1 / (1 + Math.exp(-0.368208 * pawns));
}

/** The best score as a sortable number from White's view, mates beyond every centipawn score. */
function evalValue(board: BoardView): number | null {
  const score = board.eval;
  if (!score) {
    return null;
  }
  if (score.mate != null) {
    return Math.sign(score.mate || 1) * (MATE_VALUE - Math.abs(score.mate));
  }
  return score.cp ?? null;
}

/** `+0.45`, `−1.80`, `#5`, `−#3`. */
export function formatEval(board: BoardView): string {
  const score = board.eval;
  if (!score) {
    return '';
  }
  if (score.mate != null) {
    return `${score.mate < 0 ? '−' : ''}#${Math.abs(score.mate)}`;
  }
  if (score.cp == null) {
    return '';
  }
  const sign = score.cp > 0 ? '+' : score.cp < 0 ? '−' : '';
  return `${sign}${(Math.abs(score.cp) / 100).toFixed(2)}`;
}

function bothElos(board: BoardView): [number, number] | null {
  const white = board.white.elo;
  const black = board.black.elo;
  return white == null || black == null ? null : [white, black];
}

/** The larger machine load of the two sides, or null. */
export function maxLoad(board: BoardView): number | null {
  const loads = [board.white.load, board.black.load].filter((load): load is number => load != null);
  return loads.length === 0 ? null : Math.max(...loads);
}

export function timeControlOf(board: BoardView): string {
  const white = shortForm(board.timeControl);
  return board.blackTimeControl ? `${white} / ${shortForm(board.blackTimeControl)}` : white;
}

// --- filters ---

export type VariantFilter = 'any' | 'standard' | 'chess960';
export type StatusFilter = 'playing' | 'waiting' | 'paused';

export interface BoardFilters {
  tournaments: string[];
  round: string;
  engines: string[];
  user: string;
  client: string;
  variant: VariantFilter;
  opening: string;
  timeControl: string;
  evalFrom: number | null;
  evalTo: number | null;
  moveFrom: number | null;
  moveTo: number | null;
  /** Seconds. */
  timeLeftUnder: number | null;
  eloAtLeast: number | null;
  loadAtLeast: number | null;
  status: StatusFilter[];
}

export const ALL_STATUSES: StatusFilter[] = ['playing', 'waiting', 'paused'];

export const NO_FILTERS: BoardFilters = {
  tournaments: [],
  round: '',
  engines: [],
  user: '',
  client: '',
  variant: 'any',
  opening: '',
  timeControl: '',
  evalFrom: null,
  evalTo: null,
  moveFrom: null,
  moveTo: null,
  timeLeftUnder: null,
  eloAtLeast: null,
  loadAtLeast: null,
  status: ALL_STATUSES,
};

/** Whether a round `4.1.2` starts with the given `4` or `4.1`, part by part. */
export function roundMatches(round: string, wanted: string): boolean {
  const want = wanted.trim();
  if (!want) {
    return true;
  }
  const have = round.split('.');
  const parts = want.split('.');
  return parts.length <= have.length && parts.every((part, index) => part === have[index]);
}

/** Whether a board passes every filter; `now` and `receivedAt` for the time left. */
export function matches(board: BoardView, filters: BoardFilters, receivedAt: number, now: number): boolean {
  if (filters.tournaments.length > 0 && !filters.tournaments.includes(board.tournamentId ?? '')) {
    return false;
  }
  if (!roundMatches(board.round, filters.round)) {
    return false;
  }
  if (filters.engines.length > 0 && !filters.engines.includes(nameOf(board.white)) && !filters.engines.includes(nameOf(board.black))) {
    return false;
  }
  if (filters.user && ownerOf(board.white.client) !== filters.user && ownerOf(board.black.client) !== filters.user) {
    return false;
  }
  if (filters.client && board.white.client !== filters.client && board.black.client !== filters.client) {
    return false;
  }
  if (filters.variant !== 'any' && (board.variant ?? 'standard') !== filters.variant) {
    return false;
  }
  if (filters.opening.trim()) {
    const wanted = filters.opening.trim().toLowerCase();
    const names = [board.opening?.name, board.opening?.book].filter((name): name is string => !!name);
    if (!names.some((name) => name.toLowerCase().includes(wanted))) {
      return false;
    }
  }
  if (filters.timeControl && timeControlOf(board) !== filters.timeControl) {
    return false;
  }
  if (filters.evalFrom != null || filters.evalTo != null) {
    const pawns = evalPawns(board);
    if (pawns == null || (filters.evalFrom != null && pawns < filters.evalFrom) || (filters.evalTo != null && pawns > filters.evalTo)) {
      return false;
    }
  }
  const move = moveNumber(board);
  if ((filters.moveFrom != null && move < filters.moveFrom) || (filters.moveTo != null && move > filters.moveTo)) {
    return false;
  }
  if (filters.timeLeftUnder != null && timeLeft(board, receivedAt, now) >= filters.timeLeftUnder * 1000) {
    return false;
  }
  if (filters.eloAtLeast != null) {
    const elos = bothElos(board);
    if (!elos || elos[0] < filters.eloAtLeast || elos[1] < filters.eloAtLeast) {
      return false;
    }
  }
  if (filters.loadAtLeast != null && (maxLoad(board) ?? -Infinity) < filters.loadAtLeast) {
    return false;
  }
  // an ended game shows its result as long as it keeps its place, whatever the status filter
  if (board.state !== 'ended' && !filters.status.includes(board.state)) {
    return false;
  }
  return true;
}

/** The active filters as chips: a label and the filters without it. */
export function chipsOf(filters: BoardFilters, tournamentName: (id: string) => string): { label: string; without: BoardFilters }[] {
  const chips: { label: string; without: BoardFilters }[] = [];
  const add = (label: string, without: Partial<BoardFilters>) => chips.push({ label, without: { ...filters, ...without } });
  for (const id of filters.tournaments) {
    add(tournamentName(id), { tournaments: filters.tournaments.filter((other) => other !== id) });
  }
  if (filters.round.trim()) add(t('boards.chip.round', { round: filters.round.trim() }), { round: '' });
  for (const engine of filters.engines) {
    add(engine, { engines: filters.engines.filter((other) => other !== engine) });
  }
  if (filters.user) add(t('boards.chip.user', { user: filters.user }), { user: '' });
  if (filters.client) add(filters.client, { client: '' });
  if (filters.variant !== 'any') add(filters.variant === 'chess960' ? t('common.chess960') : t('common.standard'), { variant: 'any' });
  if (filters.opening.trim()) add(t('boards.chip.opening', { opening: filters.opening.trim() }), { opening: '' });
  if (filters.timeControl) add(filters.timeControl, { timeControl: '' });
  if (filters.evalFrom != null || filters.evalTo != null) {
    const from = filters.evalFrom == null ? '−∞' : filters.evalFrom.toString();
    const to = filters.evalTo == null ? '+∞' : filters.evalTo.toString();
    add(t('boards.chip.eval', { from, to }), { evalFrom: null, evalTo: null });
  }
  if (filters.moveFrom != null || filters.moveTo != null) {
    const label =
      filters.moveTo == null
        ? t('boards.chip.moveFrom', { from: String(filters.moveFrom) })
        : filters.moveFrom == null
          ? t('boards.chip.moveTo', { to: String(filters.moveTo) })
          : t('boards.chip.moveRange', { from: String(filters.moveFrom), to: String(filters.moveTo) });
    add(label, { moveFrom: null, moveTo: null });
  }
  if (filters.timeLeftUnder != null) add(t('boards.chip.timeLeft', { seconds: filters.timeLeftUnder }), { timeLeftUnder: null });
  if (filters.eloAtLeast != null) add(t('boards.chip.elo', { elo: String(filters.eloAtLeast) }), { eloAtLeast: null });
  if (filters.loadAtLeast != null) add(t('boards.chip.load', { load: filters.loadAtLeast }), { loadAtLeast: null });
  if (ALL_STATUSES.some((status) => !filters.status.includes(status))) {
    const statuses = filters.status.map((status) => t(`boards.status.${status}`)).join(', ');
    add(statuses ? t('boards.chip.status', { statuses }) : t('boards.chip.statusNone'), { status: ALL_STATUSES });
  }
  return chips;
}

/** The choices of the list filters, from the boards in scope. */
export function choicesOf(boards: BoardView[]): {
  tournaments: { id: string; name: string }[];
  engines: string[];
  users: string[];
  clients: string[];
  timeControls: string[];
} {
  const tournaments = new Map<string, string>();
  const engines = new Set<string>();
  const users = new Set<string>();
  const clients = new Set<string>();
  const timeControls = new Set<string>();
  for (const board of boards) {
    if (board.tournamentId) {
      tournaments.set(board.tournamentId, board.tournament ?? board.tournamentId);
    }
    for (const side of [board.white, board.black]) {
      engines.add(nameOf(side));
      const user = ownerOf(side.client);
      if (user) {
        users.add(user);
      }
      clients.add(side.client);
    }
    timeControls.add(timeControlOf(board));
  }
  const sorted = (values: Set<string>) => [...values].sort((a, b) => a.localeCompare(b));
  return {
    tournaments: [...tournaments].map(([id, name]) => ({ id, name })).sort((a, b) => a.name.localeCompare(b.name)),
    engines: sorted(engines),
    users: sorted(users),
    clients: sorted(clients),
    timeControls: sorted(timeControls),
  };
}

// --- sorts ---

export type SortKey = 'order' | 'newest' | 'time' | 'decided' | 'balanced' | 'moves' | 'strongest' | 'closest' | 'load';

export const SORTS: { key: SortKey; readonly label: string }[] = (
  ['order', 'newest', 'time', 'decided', 'balanced', 'moves', 'strongest', 'closest', 'load'] as const
).map((key) => ({
  key,
  get label() {
    return t(`boards.sort.${key}`);
  },
}));

function compareRounds(a: string, b: string): number {
  const left = a.split('.').map(Number);
  const right = b.split('.').map(Number);
  for (let i = 0; i < Math.max(left.length, right.length); i++) {
    const difference = (left[i] ?? 0) - (right[i] ?? 0);
    if (difference !== 0 && Number.isFinite(difference)) {
      return difference;
    }
  }
  return a.localeCompare(b);
}

/**
 * The default order: tournament by its first game's start, then round, encounter and game as the round
 * `round.encounter.game` reads.
 */
function compareDefault(firstStart: Map<string, number>) {
  return (a: Received, b: Received): number => {
    const ta = firstStart.get(a.board.tournamentId ?? '') ?? 0;
    const tb = firstStart.get(b.board.tournamentId ?? '') ?? 0;
    if (ta !== tb) {
      return ta - tb;
    }
    const byTournament = (a.board.tournamentId ?? '').localeCompare(b.board.tournamentId ?? '');
    if (byTournament !== 0) {
      return byTournament;
    }
    return compareRounds(a.board.round, b.board.round) || a.board.id.localeCompare(b.board.id);
  };
}

/** Nulls last, whatever the direction. */
function byNumber(value: (entry: Received) => number | null, descending: boolean) {
  return (a: Received, b: Received): number => {
    const va = value(a);
    const vb = value(b);
    if (va == null || vb == null) {
      return va == null ? (vb == null ? 0 : 1) : -1;
    }
    return descending ? vb - va : va - vb;
  };
}

/** The boards in the order of the sort; ties in the default order; `reversed` turns the sort round. */
export function sortBoards(entries: Received[], sort: SortKey, reversed: boolean, now: number): Received[] {
  const firstStart = new Map<string, number>();
  for (const entry of entries) {
    const key = entry.board.tournamentId ?? '';
    const started = Date.parse(entry.board.startedAt);
    firstStart.set(key, Math.min(firstStart.get(key) ?? Infinity, Number.isNaN(started) ? Infinity : started));
  }
  const fallback = compareDefault(firstStart);
  const primary: ((a: Received, b: Received) => number) | null = (() => {
    switch (sort) {
      case 'newest':
        return byNumber((entry) => Date.parse(entry.board.startedAt), true);
      case 'time':
        return byNumber((entry) => timeLeft(entry.board, entry.receivedAt, now), false);
      case 'decided':
        return byNumber((entry) => {
          const value = evalValue(entry.board);
          return value == null ? null : Math.abs(value);
        }, true);
      case 'balanced':
        return byNumber((entry) => {
          const value = evalValue(entry.board);
          return value == null ? null : Math.abs(value);
        }, false);
      case 'moves':
        return byNumber((entry) => moveNumber(entry.board), true);
      case 'strongest':
        return byNumber((entry) => {
          const elos = bothElos(entry.board);
          return elos ? (elos[0] + elos[1]) / 2 : null;
        }, true);
      case 'closest':
        return byNumber((entry) => {
          const elos = bothElos(entry.board);
          return elos ? Math.abs(elos[0] - elos[1]) : null;
        }, false);
      case 'load':
        return byNumber((entry) => maxLoad(entry.board), true);
      default:
        return null;
    }
  })();
  const sorted = [...entries].sort((a, b) => (primary ? primary(a, b) : 0) || fallback(a, b));
  return reversed ? sorted.reverse() : sorted;
}

/** The value a board is sorted by, for its caption; empty for the default order. */
export function sortValue(entry: Received, sort: SortKey, now: number, clock: (ms: number) => string): string {
  const { board } = entry;
  switch (sort) {
    case 'decided':
    case 'balanced':
      return formatEval(board);
    case 'time':
      return clock(timeLeft(board, entry.receivedAt, now));
    case 'moves':
      return `move ${moveNumber(board)}`;
    case 'strongest': {
      const elos = bothElos(board);
      return elos ? `Elo ${Math.round((elos[0] + elos[1]) / 2)}` : '';
    }
    case 'closest': {
      const elos = bothElos(board);
      return elos ? `Δ ${Math.round(Math.abs(elos[0] - elos[1]))}` : '';
    }
    case 'load': {
      const load = maxLoad(board);
      return load == null ? '' : `×${load}`;
    }
    default:
      return '';
  }
}

// --- order ---

/** Whether a board still has its place: running, or ended less than `ENDED_KEPT_MS` ago. */
export function kept(entry: Received, now: number): boolean {
  return entry.endedAt == null || now - entry.endedAt < ENDED_KEPT_MS;
}

/**
 * The order of the boards on screen. When it settles (`settle`), the matching boards in sort order; otherwise the
 * current order without the boards that left, with the newly matching ones at the end, so that boards do not jump
 * while they are watched.
 */
export function nextOrder(current: string[], sortedMatching: string[], present: Set<string>, settle: boolean): string[] {
  if (settle) {
    return sortedMatching;
  }
  const order = current.filter((id) => present.has(id));
  const placed = new Set(order);
  for (const id of sortedMatching) {
    if (!placed.has(id)) {
      order.push(id);
      placed.add(id);
    }
  }
  return order;
}

/**
 * The order on screen when games hold their tiles (Peter 2026-12-15). The first `tiles` places are tiles: a game on
 * one keeps it until it has ended and left, or no longer matches the filter, and the freed tile goes to the first
 * waiting game in sort order, so the other boards never move. A game in `ended` that has left keeps its tile with its
 * result while no game waits for one (Peter 2026-12-16). The games after the tiles wait in sort order. A changed
 * filter or sort (`resort`) starts again from the sort.
 */
export function heldOrder(current: string[], sortedMatching: string[], tiles: number, resort: boolean, ended: ReadonlySet<string> = new Set()): string[] {
  if (resort) {
    return sortedMatching;
  }
  const matching = new Set(sortedMatching);
  const held = current.slice(0, tiles);
  const onTile = new Set(held.filter((id) => matching.has(id)));
  const waiting = sortedMatching.filter((id) => !onTile.has(id));
  const order: string[] = [];
  for (const id of held) {
    const next = onTile.has(id) ? id : (waiting.shift() ?? (ended.has(id) ? id : undefined));
    if (next !== undefined) {
      order.push(next);
    }
  }
  return [...order, ...waiting];
}

/**
 * The ended games on the first `tiles` places of `order`, as last seen in `boards` or in `previous`: what a held tile
 * shows of a finished game after it has left the stream, so that it can keep its result while nothing waits.
 */
export function endedOnTiles(
  order: string[],
  tiles: number,
  boards: ReadonlyMap<string, Received>,
  previous: ReadonlyMap<string, Received>,
): Map<string, Received> {
  const ended = new Map<string, Received>();
  for (const id of order.slice(0, tiles)) {
    const entry = boards.get(id) ?? previous.get(id);
    if (entry?.endedAt != null) {
      ended.set(id, entry);
    }
  }
  return ended;
}

// --- kept settings ---

export type PageKind = 'games' | 'tournaments' | 'tournament';

export interface BoardSettings {
  cols: number;
  rows: number;
  sort: SortKey;
  reversed: boolean;
  filters: BoardFilters;
  folded: boolean;
  /** Games keep their tiles until they end instead of following the sort every 10 s (Peter 2026-12-15). */
  hold: boolean;
}

/** One row of four boards on every page (Peter 2026-12-14), so the lists below stay in reach. */
export function defaultSettings(_kind: PageKind): BoardSettings {
  return { cols: 4, rows: 1, sort: 'order', reversed: false, filters: NO_FILTERS, folded: false, hold: false };
}

export function storageKey(kind: PageKind): string {
  return `bestnode.boards.v2.${kind}`;
}

/**
 * The stored settings of a page kind. Settings kept before the default became 4 × 1 hold the old default grid
 * whenever anything else was changed, so from them only the grid is dropped.
 */
export function storedSettings(kind: PageKind, read: (key: string) => string | null): string | null {
  const stored = read(storageKey(kind));
  if (stored !== null) {
    return stored;
  }
  const old = read(`bestnode.boards.${kind}`);
  if (!old) {
    return null;
  }
  try {
    const parsed: unknown = JSON.parse(old);
    if (!parsed || typeof parsed !== 'object') {
      return null;
    }
    const rest = { ...(parsed as Record<string, unknown>) };
    delete rest.cols;
    delete rest.rows;
    return JSON.stringify(rest);
  } catch {
    return null;
  }
}

const strings = (value: unknown): string[] =>
  Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : [];
const text = (value: unknown): string => (typeof value === 'string' ? value : '');
const number = (value: unknown): number | null => (typeof value === 'number' && Number.isFinite(value) ? value : null);

/** Settings read back from storage; anything invalid falls back to its default. */
export function parseSettings(kind: PageKind, stored: string | null): BoardSettings {
  const defaults = defaultSettings(kind);
  if (!stored) {
    return defaults;
  }
  let raw: Record<string, unknown>;
  try {
    const parsed: unknown = JSON.parse(stored);
    if (!parsed || typeof parsed !== 'object') {
      return defaults;
    }
    raw = parsed as Record<string, unknown>;
  } catch {
    return defaults;
  }
  const grid = allowed(raw.cols as number, raw.rows as number);
  const sort = SORTS.some((entry) => entry.key === raw.sort) ? (raw.sort as SortKey) : defaults.sort;
  const f = raw.filters && typeof raw.filters === 'object' ? (raw.filters as Record<string, unknown>) : {};
  const variant: VariantFilter = f.variant === 'standard' || f.variant === 'chess960' ? f.variant : 'any';
  const status = strings(f.status).filter((value): value is StatusFilter => (ALL_STATUSES as string[]).includes(value));
  const filters: BoardFilters = {
    // a tournament's page shows that tournament; it keeps no tournament filter
    tournaments: kind === 'tournament' ? [] : strings(f.tournaments),
    round: text(f.round),
    engines: strings(f.engines),
    user: text(f.user),
    client: text(f.client),
    variant,
    opening: text(f.opening),
    timeControl: text(f.timeControl),
    evalFrom: number(f.evalFrom),
    evalTo: number(f.evalTo),
    moveFrom: number(f.moveFrom),
    moveTo: number(f.moveTo),
    timeLeftUnder: number(f.timeLeftUnder),
    eloAtLeast: number(f.eloAtLeast),
    loadAtLeast: number(f.loadAtLeast),
    status: Array.isArray(f.status) ? status : ALL_STATUSES,
  };
  return {
    cols: grid ? (raw.cols as number) : defaults.cols,
    rows: grid ? (raw.rows as number) : defaults.rows,
    sort,
    reversed: raw.reversed === true,
    filters,
    folded: raw.folded === true,
    hold: raw.hold === true,
  };
}

// --- the stream's state ---

/** The live boards' state (F26): every board in scope by game, and whether the snapshot has come. */
export interface BoardStreamState {
  boards: Map<string, Received>;
  loaded: boolean;
  error: string | null;
}

export type BoardAction =
  | { type: 'snapshot'; boards: BoardView[]; at: number }
  | { type: 'board'; board: BoardView; at: number }
  | { type: 'removed'; id: string }
  | { type: 'error'; message: string };

function received(previous: Received | undefined, board: BoardView, at: number): Received {
  const endedAt = board.state === 'ended' ? (previous?.endedAt ?? at) : null;
  return { board, receivedAt: at, endedAt };
}

export function reduceBoards(state: BoardStreamState, action: BoardAction): BoardStreamState {
  switch (action.type) {
    case 'snapshot': {
      const boards = new Map<string, Received>();
      for (const board of action.boards) {
        boards.set(board.id, received(state.boards.get(board.id), board, action.at));
      }
      return { boards, loaded: true, error: null };
    }
    case 'board': {
      const boards = new Map(state.boards);
      boards.set(action.board.id, received(state.boards.get(action.board.id), action.board, action.at));
      return { ...state, boards };
    }
    case 'removed': {
      if (!state.boards.has(action.id)) {
        return state;
      }
      const boards = new Map(state.boards);
      boards.delete(action.id);
      return { ...state, boards };
    }
    case 'error':
      return { ...state, error: action.message };
  }
}
