import type { Pairing, TournamentView } from './types';

/**
 * What the game page follows once the game on screen has ended: the next game of the tournament that starts,
 * any other game being played, or one entry (`<client>/<engine>`) through its remaining games.
 */
export type FollowTarget = { kind: 'next' } | { kind: 'any' } | { kind: 'engine'; entrant: string };

/**
 * A follow choice as the game page keeps it: the target; the game it waits on to end (`from`); and which
 * other games were being played when that game was last seen being played (`seen`), so that "next" takes
 * only a game that starts afterwards, even one that started with the same update that ended `from`.
 */
export interface Follow {
  target: FollowTarget;
  from: string | null;
  seen: string[] | null;
}

/** The value of a target in the dropdown. */
export function keyOf(target: FollowTarget): string {
  return target.kind === 'engine' ? `engine:${target.entrant}` : target.kind;
}

/** The target of a dropdown value; null for none. */
export function targetOf(key: string): FollowTarget | null {
  if (key === 'next' || key === 'any') {
    return { kind: key };
  }
  if (key.startsWith('engine:') && key.length > 'engine:'.length) {
    return { kind: 'engine', entrant: key.slice('engine:'.length) };
  }
  return null;
}

/** A game still to be played or being played; an interrupted game continues in a replacement (F06). */
const open = (game: Pairing) => game.status === 'pending' || game.status === 'playing' || game.status === 'interrupted';

const involves = (game: Pairing, entrant: string) => game.white === entrant || game.black === entrant;

/**
 * Whether a target has a game left besides the one on screen: "next" a game not started yet, "any" any other
 * open game, an engine an open game of its own. Targets without one are greyed out.
 */
export function hasGames(view: TournamentView, current: string, target: FollowTarget): boolean {
  const others = view.games.filter((game) => open(game) && game.gameId !== current);
  switch (target.kind) {
    case 'next':
      return others.some((game) => game.status !== 'playing');
    case 'any':
      return others.length > 0;
    case 'engine':
      return others.some((game) => involves(game, target.entrant));
  }
}

/** Whether the game on screen is over for following: it is no longer being played in the tournament. */
export function ended(view: TournamentView, current: string): boolean {
  return !view.games.some((game) => game.status === 'playing' && game.gameId === current);
}

/** The games being played, other than the one on screen, in round, board and game order. */
export function playingIds(view: TournamentView, current: string): string[] {
  return view.games
    .filter((game) => game.status === 'playing' && game.gameId && game.gameId !== current)
    .sort((a, b) => a.round - b.round || a.board - b.board || a.game - b.game)
    .map((game) => game.gameId!);
}

/**
 * The next step of following, given the tournament and the game on screen:
 * - `stop` once the tournament no longer runs;
 * - `wait` while the game on screen is played or no game fits yet, with the follow to keep (`seen` kept
 *   up to date while the game on screen is played, taken when it had ended if it never was);
 * - `go` to a game: for "next" one that started after the game on screen ended, for "any" the first other
 *   game being played, for an engine its game being played.
 */
export function step(
  view: TournamentView,
  current: string,
  follow: Follow,
): { action: 'stop' } | { action: 'wait'; follow: Follow } | { action: 'go'; gameId: string } {
  if (view.status !== 'running') {
    return { action: 'stop' };
  }
  const waiting = follow.from === current ? follow : { ...follow, from: current, seen: null };
  const playing = playingIds(view, current);
  if (!ended(view, current)) {
    return { action: 'wait', follow: { ...waiting, seen: playing } };
  }
  const seen = waiting.seen ?? playing;
  const { target } = follow;
  const byId = (id: string) => view.games.find((game) => game.gameId === id)!;
  const next =
    target.kind === 'next'
      ? playing.find((id) => !seen.includes(id))
      : target.kind === 'any'
        ? playing[0]
        : playing.find((id) => involves(byId(id), target.entrant));
  return next ? { action: 'go', gameId: next } : { action: 'wait', follow: { ...waiting, seen } };
}
