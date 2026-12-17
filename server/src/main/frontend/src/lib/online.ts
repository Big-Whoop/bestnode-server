import { t } from './i18n';
import type { Lowering, OnlineClient, OnlineEngine, OnlineReservation, OnlineState, OnlineUser } from '@/lib/types';

/** The states, busiest first (F43). */
export const STATES: OnlineState[] = ['on-move', 'playing', 'starting', 'held', 'away', 'reserved', 'idle'];

// getters, read in the language chosen when they are shown (F48)
export const STATE_LABEL: Readonly<Record<OnlineState, string>> = Object.defineProperties(
  {} as Record<OnlineState, string>,
  Object.fromEntries(STATES.map((state) => [state, { enumerable: true, get: () => t(`online.state.${state}`) }])),
);

/** The filter chips: the states one looks for. Playing also finds engines whose game starts or is held. */
export const CHIPS: OnlineState[] = ['on-move', 'playing', 'reserved', 'idle', 'away'];

const CHIP_STATES: Partial<Record<OnlineState, OnlineState[]>> = { playing: ['playing', 'starting', 'held'] };

/** The chips chosen when the page opens: everything but idle. */
export const DEFAULT_CHIPS: OnlineState[] = CHIPS.filter((state) => state !== 'idle');

/** The states the chosen chips find. */
export function chipStates(chips: Set<OnlineState>): Set<OnlineState> {
  return new Set([...chips].flatMap((chip) => CHIP_STATES[chip] ?? [chip]));
}

/** What a reserved engine's next game waits for, in words. */
export function waitsFor(reservation: OnlineReservation): string {
  switch (reservation.waitsFor) {
    case 'next-round':
      return t('online.waits.nextRound');
    case 'pause':
      return t('online.waits.pause');
    case 'no-game-left':
      return t('online.waits.noGameLeft');
    case 'opponent-playing':
      return t('online.waits.opponent');
    case 'room':
      return t('online.waits.room');
    default:
      return t('online.waits.nextGame');
  }
}

/** "lowering to 8 threads · 16 GB after Cup A, Cup B": a client's pending lowering (F44). */
export function loweringText(lowering: Lowering): string {
  const params = { threads: lowering.limits.threads, memory: memory(lowering.limits.memoryMb) };
  if (lowering.when === 'after-games') {
    return t('online.lowering.afterGames', params);
  }
  const names = (lowering.tournaments ?? []).map((tournament) => tournament.name);
  return names.length > 0
    ? t('online.lowering.afterNamed', { ...params, names: names.join(', ') })
    : t('online.lowering.afterTournaments', params);
}

/** "2 on move, 1 idle": the engines' states counted, busiest first. */
export function summary(engines: OnlineEngine[]): string {
  return STATES.map((state) => [state, engines.filter((engine) => engine.state === state).length] as const)
    .filter(([, count]) => count > 0)
    .map(([state, count]) => t(`online.count.${state}`, { count }))
    .join(', ');
}

/** With parallel games, how many games the engine is in per state, such as "on move in 1, playing in 1". */
export function gameCounts(engine: OnlineEngine): string | null {
  if (engine.games.length < 2) {
    return null;
  }
  return (['on-move', 'playing', 'starting', 'held', 'away'] as OnlineState[])
    .map((state) => [state, engine.games.filter((game) => game.state === state).length] as const)
    .filter(([, count]) => count > 0)
    .map(([state, count]) => t(`online.inGames.${state as 'on-move' | 'playing' | 'starting' | 'held' | 'away'}`, { count }))
    .join(', ');
}

/** "for 2 h 14 min": how long since `iso`, at `now`. */
export function connectedFor(iso: string, now: number): string {
  const minutes = Math.max(0, Math.floor((now - Date.parse(iso)) / 60_000));
  if (minutes < 1) {
    return t('online.since.now');
  }
  if (minutes < 60) {
    return t('online.since.minutes', { minutes });
  }
  const hours = Math.floor(minutes / 60);
  if (hours < 48) {
    return minutes % 60 === 0 ? t('online.since.hours', { hours }) : t('online.since.hoursMinutes', { hours, minutes: minutes % 60 });
  }
  return t('online.since.days', { days: Math.floor(hours / 24) });
}

/** "4 GB" or "512 MB". */
export function memory(mb: number): string {
  return mb >= 1024 ? `${Math.round((mb / 1024) * 10) / 10} GB` : `${mb} MB`;
}

/** Whether an engine matches the text filter (its name) and the chosen states. */
function engineMatches(engine: OnlineEngine, text: string, states: Set<OnlineState>): boolean {
  const byText = !text || engine.displayName.toLowerCase().includes(text) || engine.name.toLowerCase().includes(text);
  return byText && (states.size === 0 || states.has(engine.state));
}

/**
 * The tree cut to the filter: a user or client whose name matches keeps all its engines that are in the chosen
 * states; otherwise only the engines that match remain, with their parents. Users without a client match by name
 * when no state or idle is chosen; a connected client still starting its engines matches when starting is chosen.
 */
export function filterTree(users: OnlineUser[], query: string, states: Set<OnlineState>): OnlineUser[] {
  const text = query.trim().toLowerCase();
  if (!text && states.size === 0) {
    return users;
  }
  const result: OnlineUser[] = [];
  for (const user of users) {
    const userMatches = !text || user.username.toLowerCase().includes(text);
    const clients: OnlineClient[] = [];
    for (const client of user.clients) {
      const clientMatches = userMatches || client.name.toLowerCase().includes(text);
      const engines = client.engines.filter((engine) => engineMatches(engine, clientMatches ? '' : text, states));
      const startingEngines = client.connectedAt != null && client.engines.length === 0 && states.has('starting');
      if (engines.length > 0 || (startingEngines && clientMatches)) {
        clients.push({ ...client, engines });
      }
    }
    if (clients.length > 0) {
      result.push({ ...user, clients });
    } else if (user.clients.length === 0 && userMatches && (states.size === 0 || states.has('idle'))) {
      result.push(user);
    }
  }
  return result;
}

/** How many engines of connected clients the state filter hides, none when no state is chosen. */
export function hiddenByStates(users: OnlineUser[], states: Set<OnlineState>): number {
  if (states.size === 0) {
    return 0;
  }
  return users
    .flatMap((user) => user.clients.filter((client) => client.connectedAt != null).flatMap((client) => client.engines))
    .filter((engine) => !states.has(engine.state)).length;
}

/** The engines on the page. */
export function engineCount(users: OnlineUser[]): number {
  return users.reduce((sum, user) => sum + user.clients.reduce((inner, client) => inner + client.engines.length, 0), 0);
}
