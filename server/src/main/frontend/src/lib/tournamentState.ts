import { t } from './i18n';
import { andList } from './pause';
import type {
  Account,
  Candidate,
  ClientView,
  EngineView,
  EntryView,
  Filler,
  Pairing,
  PauseState,
  Slot,
  SlotRequest,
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
  | { type: 'requests'; requests: SlotRequest[]; version: number }
  | { type: 'fillers'; fillers: Filler[]; version: number }
  | { type: 'candidates'; candidates: Candidate[]; version: number }
  | { type: 'pause'; state: PauseState; version: number }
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
        view: {
          ...next,
          status: action.status.status,
          startedAt: action.status.startedAt,
          endedAt: action.status.endedAt,
          queue: action.status.queue ?? null,
          start: action.status.start ?? null,
        },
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
    case 'requests':
      return { ...state, view: { ...next, requests: action.requests } };
    case 'fillers':
      return { ...state, view: { ...next, fillers: action.fillers } };
    case 'candidates':
      return { ...state, view: { ...next, autoJoinCandidates: action.candidates } };
    case 'pause':
      return { ...state, view: { ...next, pause: action.state.pause ?? null, waiting: action.state.waiting } };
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

/**
 * The question asked before a tournament is deleted, or null when the account may not delete it: its owner as long
 * as it has not started, an admin in every state.
 */
export function deleteQuestion(view: TournamentView, owner: boolean, admin: boolean): string | null {
  if (!admin && !(owner && view.startedAt == null)) {
    return null;
  }
  const name = view.settings.name;
  const played = view.games.filter((game) => game.status === 'played').length;
  const playing = view.games.filter((game) => game.status === 'playing').length;
  if (view.status === 'running') {
    if (played > 0) {
      const stopped =
        playing === 0 ? '' : playing === 1 ? t('delete.stoppedOne') : t('delete.stoppedMany', { count: playing });
      return t('delete.runningPlayed', { name, stopped, count: played });
    }
    return playing === 0
      ? t('delete.running', { name })
      : playing === 1
        ? t('delete.runningGame', { name })
        : t('delete.runningGames', { name, count: playing });
  }
  if (played > 0) {
    return t('delete.played', { name, count: played });
  }
  return t('delete.plain', { name });
}

/** Why an engine of a client cannot enter, as the server would answer; null when it can. */
export function whyNotEnter(client: ClientView, engine: EngineView, view: TournamentView): string | null {
  const { settings } = view;
  if (view.status !== 'registering') {
    return t('enter.closed');
  }
  if (view.entries.some((entry) => entry.id === `${client.name}/${engine.name}`)) {
    return t('enter.entered');
  }
  if (!client.connected) {
    return t('enter.notConnected');
  }
  if (settings.multiPv >= 2 && (engine.multiPvMax ?? 0) < settings.multiPv) {
    return engine.multiPvMax == null ? t('enter.lacksMultiPv') : t('enter.lacksMultiPvAtLeast', { multiPv: String(settings.multiPv) });
  }
  if (settings.ponder && !engine.ponder) {
    return t('enter.lacksPonder');
  }
  if (settings.variant === 'chess960' && !engine.chess960) {
    return t('enter.lacksChess960');
  }
  // One game's footprint per entry of the client must fit its hard limits (F22); the server also counts the
  // client's running tournaments.
  const limits = client.limits;
  if (!limits) {
    return t('enter.notReported');
  }
  const footprints = view.entries
    .filter((entry) => entry.client === client.name && entry.status === 'active')
    .map((entry) => client.engines.find((each) => each.name === entry.engine)?.footprint)
    .concat(engine.footprint);
  const threads = footprints.reduce((sum, footprint) => sum + (footprint?.threads ?? 0), 0);
  const memoryMb = footprints.reduce((sum, footprint) => sum + (footprint?.memoryMb ?? 0), 0);
  if (threads > limits.threads || memoryMb > limits.memoryMb) {
    return t('enter.limits', { client: client.name, limits: limitsText(limits) });
  }
  return null;
}

/** The user an entry belongs to: the first part of its client, `username/client`. */
export function userOf(client: string): string {
  const slash = client.indexOf('/');
  return slash < 0 ? client : client.slice(0, slash);
}

/** The user slots of a user that no entry fills yet. */
export function emptySlotsOf(view: TournamentView, username: string): Slot[] {
  return view.settings.slots.filter(
    (slot) => slot.user === username && !view.entries.some((entry) => entry.slot === slot.id && entry.status === 'active'),
  );
}

/** How many open slots no entry fills yet. */
export function freeOpenSlots(view: TournamentView): number {
  return Math.max(0, view.settings.openSlots - view.entries.filter((entry) => entry.slot === 'open').length);
}

/**
 * How a user brings one more engine (F05, F30): `enter` a slot (an empty user slot of theirs, else a free open slot
 * when they have none yet), `filler` when they have an entry and the tournament has open slots, `ask` the owner
 * when they already have a slot and it has none, or nothing, with the reason. In yolo mode every slot is everyone's.
 */
export type Way = { kind: 'enter'; slot: string } | { kind: 'filler' } | { kind: 'ask' } | { kind: 'none'; reason: string };

export function wayIn(view: TournamentView, account: Account | null): Way {
  if (!account) {
    return { kind: 'none', reason: t('enter.signIn') };
  }
  if (view.status !== 'registering') {
    return { kind: 'none', reason: t('enter.closed') };
  }
  if (account.yolo) {
    const empty = view.settings.slots.find(
      (slot) => slot.user != null && !view.entries.some((entry) => entry.slot === slot.id && entry.status === 'active'),
    );
    if (empty?.id) {
      return { kind: 'enter', slot: empty.id };
    }
    if (freeOpenSlots(view) > 0) {
      return { kind: 'enter', slot: 'open' };
    }
    // every open slot is taken: one more engine waits as filler (F30)
    return view.settings.openSlots > 0 ? { kind: 'filler' } : { kind: 'none', reason: t('enter.noSlot') };
  }
  const mine = emptySlotsOf(view, account.username);
  if (mine.length > 0 && mine[0].id) {
    return { kind: 'enter', slot: mine[0].id };
  }
  const tookOpen = view.entries.some((entry) => entry.slot === 'open' && userOf(entry.client) === account.username);
  const hasEntry = view.entries.some((entry) => entry.status === 'active' && userOf(entry.client) === account.username);
  if (!tookOpen && freeOpenSlots(view) > 0) {
    return { kind: 'enter', slot: 'open' };
  }
  if (hasEntry && view.settings.openSlots > 0) {
    return { kind: 'filler' };
  }
  const invited = view.settings.slots.some((slot) => slot.user === account.username);
  if (invited || tookOpen) {
    return { kind: 'ask' };
  }
  return { kind: 'none', reason: t('enter.noOpenSlot') };
}

/** What auto-join brings when a registering tournament starts now (F21). */
export interface AutoJoinPreview {
  /** The engines that match now. */
  engines: number;
  /** Their users. */
  users: number;
  /** The open slots no entry fills yet. */
  openSlots: number;
  /** The invited users' slots no entry fills yet. */
  invitedSlots: number;
  /** How many engines would join: one per invited slot whose user has an engine, then the open slots left after the fillers. */
  joining: number;
  /** The fillers offered, which take the free open slots first (F30). */
  fillers: number;
}

/** What auto-join would bring at the start, or null when the tournament does not fill slots that way. */
export function autoJoinPreview(view: TournamentView): AutoJoinPreview | null {
  if (view.status !== 'registering' || !view.settings.autoJoin) {
    return null;
  }
  const candidates = view.autoJoinCandidates ?? [];
  const perUser = new Map<string, number>();
  candidates.forEach((candidate) => perUser.set(candidate.user, (perUser.get(candidate.user) ?? 0) + 1));
  // an engine that joins by itself never fills a gauntlet's challenger slot (F17)
  const gauntlet = view.settings.format === 'gauntlet';
  const invited = view.settings.slots.filter(
    (slot) =>
      slot.user != null &&
      !(gauntlet && slot.challenger) &&
      !view.entries.some((entry) => entry.slot === slot.id && entry.status === 'active'),
  );
  const openSlots = freeOpenSlots(view);
  let joining = 0;
  const filledInvited = new Set<string>();
  // an engine offered as filler is counted with the fillers, not again here (F30)
  const offered = new Set((view.fillers ?? []).map((filler) => `${filler.client}/${filler.engine}`));
  const left = new Map<string, number>();
  candidates
    .filter((candidate) => !offered.has(`${candidate.client}/${candidate.engine}`))
    .forEach((candidate) => left.set(candidate.user, (left.get(candidate.user) ?? 0) + 1));
  for (const slot of invited) {
    const engines = left.get(slot.user!) ?? 0;
    if (engines > 0) {
      left.set(slot.user!, engines - 1);
      filledInvited.add(slot.user!);
      joining++;
    }
  }
  // the open slots are shared among the users, fillers first (F30); every engine left may take one
  const fillers = offeredFillers(view);
  const engines = [...left.values()].reduce((sum, count) => sum + count, 0);
  joining += Math.min(Math.max(0, openSlots - fillers), engines);
  return { engines: candidates.length, users: perUser.size, openSlots, invitedSlots: invited.length, joining, fillers };
}

/** The fillers offered for engines that are not entered yet (F30). */
export function offeredFillers(view: TournamentView): number {
  return (view.fillers ?? []).filter((filler) => !view.entries.some((entry) => entry.id === `${filler.client}/${filler.engine}`)).length;
}

/** How many fillers would enter if the tournament started now: as many as free open slots allow (F30). */
export function fillersJoining(view: TournamentView): number {
  return view.status === 'registering' ? Math.min(offeredFillers(view), freeOpenSlots(view)) : 0;
}

/** The auto-join line of a registering tournament (F21). */
export function autoJoinText(preview: AutoJoinPreview): string {
  const slots = [
    preview.openSlots > 0 ? t('autoJoin.openSlots', { count: preview.openSlots }) : null,
    preview.invitedSlots > 0 ? t('autoJoin.invitedSlots', { count: preview.invitedSlots }) : null,
  ].filter((slot): slot is string => slot != null);
  if (slots.length === 0) {
    return t('autoJoin.nothing');
  }
  const matching =
    preview.engines === 0
      ? t('autoJoin.noEngine')
      : t('autoJoin.engines', { count: preview.engines, users: t('autoJoin.users', { count: preview.users }) });
  const params = { matching, slots: andList(slots), count: preview.openSlots + preview.invitedSlots };
  return preview.fillers > 0 && preview.openSlots > 0 ? t('autoJoin.lineFillers', params) : t('autoJoin.line', params);
}

/** How a client's hard limits read: `16 threads, 64.0 GB, auto-join 25 %` (F22). */
export function limitsText(limits: ClientView['limits']): string {
  if (!limits) {
    return '';
  }
  const memory = limits.memoryMb < 1024 ? `${limits.memoryMb} MB` : `${(limits.memoryMb / 1024).toFixed(1)} GB`;
  return t('limits.text', { count: limits.threads, memory, percent: limits.autoJoinPercent });
}

/** A game's result from its status: `1-0`, `+/−` for forfeits, `playing`, or empty while pending. */
export function gameResult(game: Pairing): string {
  switch (game.status) {
    case 'played':
      return game.outcome === '1/2-1/2' ? '½-½' : (game.outcome ?? '');
    case 'forfeit':
      return game.outcome === '1-0' ? '+/−' : game.outcome === '0-1' ? '−/+' : '−/−';
    case 'playing':
      return t('pairing.playing');
    case 'aborted':
      return t('pairing.aborted');
    case 'interrupted':
      return t('pairing.interrupted');
    default:
      return '';
  }
}

/**
 * The games by round, in playing order, and who sits the round out: with an odd number of entries the Berger table
 * pairs one entry with the bye each round, which is no game and is shown apart from the games. A gauntlet has no
 * byes (F17): pass its `entrants`, and those without a game in a round sit it out.
 */
export function rounds(games: Pairing[], entrants: string[] = []): { round: number; games: Pairing[]; sittingOut: string[] }[] {
  const byRound = new Map<number, { games: Pairing[]; sittingOut: string[] }>();
  for (const game of games) {
    const round = byRound.get(game.round) ?? { games: [], sittingOut: [] };
    byRound.set(game.round, round);
    if (game.status === 'bye') {
      const entrant = game.white ?? game.black;
      // a double round robin has the bye twice per round
      if (entrant && !round.sittingOut.includes(entrant)) {
        round.sittingOut.push(entrant);
      }
      continue;
    }
    round.games.push(game);
  }
  for (const round of byRound.values()) {
    for (const entrant of entrants) {
      if (!round.sittingOut.includes(entrant) && !round.games.some((game) => game.white === entrant || game.black === entrant)) {
        round.sittingOut.push(entrant);
      }
    }
  }
  return [...byRound.entries()].sort(([a], [b]) => a - b).map(([round, list]) => ({ round, ...list }));
}

/**
 * The rounds the game page's tournament column shows (Peter, 2026-12-14): while the tournament runs, only the rounds
 * with a game being played and the round of the game on screen (`current`); with `onlyRunning` also only those games
 * in them, without who sits out. A tournament that does not run shows every round, as there is none being played.
 */
export function shownRounds<R extends { games: Pairing[]; sittingOut: string[] }>(
  list: R[],
  running: boolean,
  current: string | undefined,
  onlyRunning: boolean,
): R[] {
  if (!running) {
    return list;
  }
  const shown = (game: Pairing) => game.status === 'playing' || (current != null && game.gameId === current);
  return list
    .filter((round) => round.games.some(shown))
    .map((round) => (onlyRunning ? { ...round, games: round.games.filter(shown), sittingOut: [] } : round));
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

/**
 * The terminations that mean an engine failed: it broke the rules (an illegal move, a move not in UCI notation) or
 * its side abandoned the game (the engine crashed or quit, did not get ready in time, its client stayed away; also
 * a withdrawal during the game, which the pairing cannot tell apart). A flag that fell is a chess result and no
 * failure; an interrupted game is the server's doing, not an engine's.
 */
const FAILURES = new Set(['rules infraction', 'abandoned']);

/** The side whose engine failed in a played game, or null when the game ended without a failure. */
export function failedSide(game: Pairing): 'white' | 'black' | null {
  if (game.status !== 'played' || game.termination == null || !FAILURES.has(game.termination)) {
    return null;
  }
  return game.outcome === '1-0' ? 'black' : game.outcome === '0-1' ? 'white' : null;
}

/**
 * Games of a round or a tournament by state: completed (played without a failure, or forfeited), failed (played,
 * and an engine failed, see {@link failedSide}), running and pending (the rest).
 */
export interface GameCounts {
  completed: number;
  failed: number;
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
  const counts = { completed: 0, failed: 0, running: 0, pending: 0 };
  for (const game of games) {
    if (game.status === 'bye') {
      continue;
    }
    if (failedSide(game) != null) {
      counts.failed++;
    } else if (game.status === 'played' || game.status === 'forfeit') {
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
export function progressOf(view: Pick<TournamentView, 'games' | 'settings' | 'status'> & Partial<Pick<TournamentView, 'roundsPerCycle'>>): Progress {
  const byRound = rounds(view.games).map(({ round, games }) => ({ round, ...countOf(games) }));
  const total = countOf(view.games);
  // a Swiss pairs each round when the one before is done (F36): the rounds not yet paired are grey segments whose
  // games, as many as in the last paired round, count as pending, so the total is the whole tournament's
  if (view.settings.format === 'swiss' && view.status === 'running') {
    const last = byRound.at(-1);
    const perRound = last ? last.completed + last.failed + last.running + last.pending : 0;
    for (let round = byRound.length + 1; round <= (view.roundsPerCycle ?? 0); round++) {
      byRound.push({ round, completed: 0, failed: 0, running: 0, pending: perRound });
      total.pending += perRound;
    }
  }
  const open = view.games.filter((game) => game.status === 'pending' || game.status === 'playing' || game.status === 'interrupted');
  const roundByRound = playsInRounds(view);
  const lowest = open.length > 0 ? Math.min(...open.map((game) => game.round)) : null;
  const released = roundByRound && view.status === 'running' && lowest != null ? (byRound.find((round) => round.round === lowest) ?? null) : null;
  return { rounds: byRound, total, released };
}

/** Whether the tournament is played round by round (F11), as a Swiss always is (F36): its progress has a segment per round. */
export function playsInRounds(view: Pick<TournamentView, 'settings'>): boolean {
  return view.settings.roundMode === 'round-by-round' || view.settings.format === 'swiss';
}

/** The game an entry is playing now, if any. */
export function liveGameOf(games: Pairing[], entrant: string): string | null {
  const game = games.find((candidate) => candidate.status === 'playing' && (candidate.white === entrant || candidate.black === entrant));
  return game?.gameId ?? null;
}

/** A pairing's label, `round.board.game`. */
export function labelOf(game: Pairing): string {
  return `${game.round}.${game.board}.${game.game}`;
}
