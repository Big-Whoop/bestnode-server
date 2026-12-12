import type {
  ClientView,
  EngineView,
  EntryView,
  Pairing,
  Standings,
  StatusView,
  TournamentSettings,
  TournamentStatus,
  TournamentView,
} from './types';

/** A tournament page's state: the tournament as the server sent it, and whether it still exists. */
export interface TournamentState {
  view: TournamentView | null;
  deleted: boolean;
  error: string | null;
}

export type TournamentAction =
  | { type: 'snapshot'; view: TournamentView }
  | { type: 'entry'; entry: EntryView; version: number }
  | { type: 'settings'; settings: TournamentSettings; version: number }
  | { type: 'status'; status: StatusView; version: number }
  | { type: 'pairing'; games: Pairing[]; version: number }
  | { type: 'gameStarted'; game: Pairing; version: number }
  | { type: 'result'; game: Pairing; version: number }
  | { type: 'standings'; standings: Standings; version: number }
  | { type: 'deleted' }
  | { type: 'error'; message: string };

export const initialTournamentState: TournamentState = { view: null, deleted: false, error: null };

const sameGame = (a: Pairing, b: Pairing) => a.round === b.round && a.board === b.board && a.game === b.game;

export function reduceTournament(state: TournamentState, action: TournamentAction): TournamentState {
  switch (action.type) {
    case 'snapshot':
      return { ...state, view: action.view, error: null };
    case 'deleted':
      return { ...state, deleted: true };
    case 'error':
      return { ...state, error: action.message };
    default:
      break;
  }
  const view = state.view;
  if (!view || action.version <= view.version) {
    return state;
  }
  const next = { ...view, version: action.version };
  switch (action.type) {
    case 'entry': {
      const others = view.entries.filter((entry) => entry.id !== action.entry.id);
      const entries =
        action.entry.status === 'removed'
          ? others
          : [...others, action.entry].sort((a, b) => a.number - b.number);
      return { ...state, view: { ...next, entries } };
    }
    case 'settings':
      return { ...state, view: { ...next, settings: action.settings } };
    case 'status':
      return {
        ...state,
        view: { ...next, status: action.status.status, startedAt: action.status.startedAt, endedAt: action.status.endedAt },
      };
    case 'pairing':
      return { ...state, view: { ...next, games: action.games } };
    case 'gameStarted':
    case 'result':
      return {
        ...state,
        view: { ...next, games: view.games.map((game) => (sameGame(game, action.game) ? action.game : game)) },
      };
    case 'standings':
      return { ...state, view: { ...next, standings: action.standings } };
  }
}

export type TournamentActionName = 'enter' | 'remove' | 'withdraw' | 'edit' | 'delete' | 'start' | 'cancel';

/** What the tournament's status allows. */
export function allowedActions(status: TournamentStatus, entries: number): TournamentActionName[] {
  switch (status) {
    case 'registering':
      return entries >= 2 ? ['enter', 'remove', 'edit', 'delete', 'start'] : ['enter', 'remove', 'edit', 'delete'];
    case 'running':
      return ['withdraw', 'cancel'];
    default:
      return [];
  }
}

/** Why an engine of a client cannot enter, as the server would answer; null when it can. */
export function whyNotEnter(client: ClientView, engine: EngineView, view: TournamentView, maxEntrantsLimit = 64): string | null {
  const { settings } = view;
  if (view.status !== 'registering') {
    return 'entries are closed';
  }
  if (view.entries.some((entry) => entry.id === `${client.name}/${engine.name}`)) {
    return 'already entered';
  }
  if (!client.connected) {
    return 'not connected';
  }
  if (settings.access === 'closed' && !settings.allowedClients.includes(client.name)) {
    return 'not allowed in this closed tournament';
  }
  if (view.entries.length >= (settings.maxEntrants ?? maxEntrantsLimit)) {
    return 'the tournament is full';
  }
  if (settings.multiPv >= 2 && (engine.multiPvMax ?? 0) < settings.multiPv) {
    return engine.multiPvMax == null ? 'lacks MultiPV' : `lacks MultiPV ≥ ${settings.multiPv}`;
  }
  if (settings.ponder && !engine.ponder) {
    return 'lacks Ponder';
  }
  const own = view.entries.filter((entry) => entry.client === client.name && entry.status === 'active').length;
  const limits = client.limits ?? { loaded: 1, busy: 1 };
  if (own > 0 && limits.loaded < 2) {
    return `${client.name} allows only 1 loaded engine, so two of its engines cannot meet`;
  }
  if (own > 0 && settings.ponder && limits.busy < 2) {
    return `${client.name} allows only 1 busy engine, so two of its engines cannot meet with pondering`;
  }
  return null;
}

/** How a client's limits read: `2 loaded, 1 busy`. */
export function limitsText(limits: ClientView['limits']): string {
  return limits ? `${limits.loaded} loaded, ${limits.busy} busy` : '';
}

/** A game's result from its status: `1-0`, `+/−` for forfeits, `playing`, or empty while pending. */
export function gameResult(game: Pairing): string {
  switch (game.status) {
    case 'played':
      return game.outcome ?? '';
    case 'forfeit':
      return game.outcome === '1-0' ? '+/−' : game.outcome === '0-1' ? '−/+' : '−/−';
    case 'playing':
      return 'playing';
    case 'bye':
      return 'bye';
    case 'aborted':
      return 'aborted';
    case 'interrupted':
      return game.resume?.ready ? 'resumed' : 'interrupted';
    default:
      return '';
  }
}

/** The games by round, in playing order; a bye once per round, also in a double round robin. */
export function rounds(games: Pairing[]): { round: number; games: Pairing[] }[] {
  const byRound = new Map<number, Pairing[]>();
  for (const game of games) {
    if (game.status === 'bye' && game.game > 1) {
      continue;
    }
    byRound.set(game.round, [...(byRound.get(game.round) ?? []), game]);
  }
  return [...byRound.entries()].sort(([a], [b]) => a - b).map(([round, list]) => ({ round, games: list }));
}

/** `1½`, `2`, `0` for points. */
export function formatPoints(points: number): string {
  const whole = Math.floor(points);
  const half = points - whole >= 0.5;
  if (half) {
    return whole === 0 ? '½' : `${whole}½`;
  }
  return String(whole);
}

/** The round being played: the first with a game not yet decided, else the last; and how many there are. */
/** Games of a round or a tournament by state: completed (played or forfeited), running and pending (the rest). */
export interface GameCounts {
  completed: number;
  running: number;
  pending: number;
}

/** A round's games by state, byes left out. */
export interface RoundCounts extends GameCounts {
  round: number;
}

/** What the progress bar shows (F11): every round's counts, the totals and, round by round, the released round. */
export interface Progress {
  rounds: RoundCounts[];
  total: GameCounts;
  /** The round being played in round by round mode, or null (available opponents, or nothing left to play). */
  released: RoundCounts | null;
}

function countOf(games: Pairing[]): GameCounts {
  const counts = { completed: 0, running: 0, pending: 0 };
  for (const game of games) {
    if (game.status === 'bye') {
      continue;
    }
    if (game.status === 'played' || game.status === 'forfeit') {
      counts.completed++;
    } else if (game.status === 'playing') {
      counts.running++;
    } else {
      counts.pending++;
    }
  }
  return counts;
}

/** The progress of a tournament; settings stored before F11 play with available opponents. */
export function progressOf(view: Pick<TournamentView, 'games' | 'settings' | 'status'>): Progress {
  const byRound = rounds(view.games).map(({ round, games }) => ({ round, ...countOf(games) }));
  const total = countOf(view.games);
  const open = view.games.filter((game) => game.status === 'pending' || game.status === 'playing' || game.status === 'interrupted');
  const roundByRound = view.settings.roundMode === 'round-by-round';
  const lowest = open.length > 0 ? Math.min(...open.map((game) => game.round)) : null;
  const released = roundByRound && view.status === 'running' && lowest != null ? (byRound.find((round) => round.round === lowest) ?? null) : null;
  return { rounds: byRound, total, released };
}

/** The game an entry is playing now, if any. */
export function liveGameOf(games: Pairing[], entrant: string): string | null {
  const game = games.find((candidate) => candidate.status === 'playing' && (candidate.white === entrant || candidate.black === entrant));
  return game?.gameId ?? null;
}

/** The label of a game's pairing while it waits for a resume in a running tournament (F06), else null. */
export function resumableOf(view: TournamentView, gameId: string): string | null {
  const pairing = waitingForResume(view).find((game) => game.gameId === gameId);
  return pairing ? labelOf(pairing) : null;
}

/** The pairings of a running tournament that a client interruption stopped and nobody resumed yet. */
export function waitingForResume(view: TournamentView): Pairing[] {
  if (view.status !== 'running') {
    return [];
  }
  return view.games.filter((game) => game.status === 'interrupted' && game.resume != null && !game.resume.ready);
}

/** A pairing's label, `round.board.game`. */
export function labelOf(game: Pairing): string {
  return `${game.round}.${game.board}.${game.game}`;
}
