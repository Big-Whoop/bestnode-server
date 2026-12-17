import { displayNames, ownerLine, partsOf } from './names';
import { formatPoints } from './tournamentState';
import { pawns } from './adjudication';
import type { Adjudication, Color, GameView, Pairing, RankingView, StrongGame, TournamentView, Variant } from './types';

/**
 * What the game page follows once the game on screen has ended: the next game of the tournament that starts,
 * any other game being played, one entry (`<client>/<engine>`) through its remaining games, the strongest game of
 * the tournament by its standings, or the strongest game of a variant on the whole site by its ranking (F49).
 */
export type FollowTarget =
  | { kind: 'next' }
  | { kind: 'any' }
  | { kind: 'engine'; entrant: string }
  | { kind: 'strongest' }
  | { kind: 'site'; variant: Variant };

/**
 * A follow choice as the game page keeps it: the target; the game it waits on to end (`from`); and which
 * other games were being played when that game was last seen being played, or when the target was chosen
 * (`seen`), so that "next" takes only a game that starts afterwards, even one that started with the same
 * update that ended `from`. `seen` is null until then: a page opened on a game that has already ended,
 * by the Back button or from the rounds, does not move on its own. `to` is the game it goes to once `from` has
 * ended, while the page counts down to it.
 */
export interface Follow {
  target: FollowTarget;
  from: string | null;
  seen: string[] | null;
  to?: string | null;
  /** When the page saw `to` start, in ms since the epoch: the game waits for the page from about then (ADR 0025). */
  toAt?: number | null;
  /** When the page first saw `from` ended, in ms since the epoch, while it settles on an "any" or engine game. */
  endedAt?: number | null;
  /** Set when the page chose the follow by itself (a tournament not started yet follows "next"); no leave guard then. */
  auto?: boolean;
  /**
   * For a follow of the site chosen on this page: the page has not seen the site's games yet, so that the first list
   * it gets counts as `seen`, as the tournament's games do when another target is chosen (F49).
   */
  unseen?: boolean;
}

/** The value of a target in the dropdown. */
export function keyOf(target: FollowTarget): string {
  switch (target.kind) {
    case 'engine':
      return `engine:${target.entrant}`;
    case 'site':
      return `site:${target.variant}`;
    default:
      return target.kind;
  }
}

/** The target of a dropdown value; null for none. */
export function targetOf(key: string): FollowTarget | null {
  if (key === 'next' || key === 'any' || key === 'strongest') {
    return { kind: key };
  }
  if (key === 'site:standard' || key === 'site:chess960') {
    return { kind: 'site', variant: key.slice('site:'.length) as Variant };
  }
  if (key.startsWith('engine:') && key.length > 'engine:'.length) {
    return { kind: 'engine', entrant: key.slice('engine:'.length) };
  }
  return null;
}

/**
 * Whether the tournament has started but its games have not come yet: the start tells the status first and the
 * pairings after it, a moment later for a large tournament. A running tournament always has pairings, byes included.
 */
const unpaired = (view: TournamentView) => view.status === 'running' && view.games.length === 0;

/** A game still to be played or being played; an interrupted game continues in a replacement (F06). */
const open = (game: Pairing) => game.status === 'pending' || game.status === 'playing' || game.status === 'interrupted';

const involves = (game: Pairing, entrant: string) => game.white === entrant || game.black === entrant;

/**
 * Whether a target has a game left besides the one on screen: "next" a game not started yet (an interrupted
 * game continues, it does not start fresh), "any" any other
 * open game, an engine an open game of its own. Targets without one are greyed out.
 */
export function hasGames(view: TournamentView, current: string, target: FollowTarget): boolean {
  if (view.status === 'registering' || unpaired(view)) {
    // Before the start every game is still to come: any target fits but an engine that is out.
    return target.kind !== 'engine' || view.entries.some((entry) => entry.id === target.entrant && entry.status === 'active');
  }
  const others = view.games.filter((game) => open(game) && game.gameId !== current);
  switch (target.kind) {
    case 'next':
      return others.some((game) => game.status === 'pending');
    case 'any':
    case 'strongest':
      return others.length > 0;
    case 'engine':
      return others.some((game) => involves(game, target.entrant));
    case 'site':
      // The site always may have a game somewhere.
      return true;
  }
}

/** The tournament's variant, standard unless it says otherwise. */
export const variantOf = (view: TournamentView): Variant => view.settings.variant ?? 'standard';

/**
 * Each entrant's place on the site in a ranking (F49): the place of its setup that played last, among setups with a
 * place; entrants without one are left out.
 */
export function sitePlaces(ranking: RankingView | null): Map<string, number> {
  const places = new Map<string, { place: number; lastPlayed: string }>();
  for (const row of ranking?.setups ?? []) {
    if (row.place == null) {
      continue;
    }
    const known = places.get(row.setup);
    if (!known || row.lastPlayed > known.lastPlayed) {
      places.set(row.setup, { place: row.place, lastPlayed: row.lastPlayed });
    }
  }
  return new Map([...places].map(([entrant, { place }]) => [entrant, place]));
}

/**
 * The entrants of a tournament from the strongest down (F49): by their place in the standings, in the order the
 * standings list them; before any of them has played a counted game by their place on the site (`site`), those without
 * one after those with one, in the order of the standings. The strongest is 0.
 */
export function strength(view: TournamentView, site: Map<string, number> = new Map()): Map<string, number> {
  const lines = view.standings.standings;
  const unplayed = lines.every((line) => line.played === 0);
  const order = unplayed
    ? lines
        .map((line, index) => ({ line, index, place: site.get(line.entrant) ?? Number.MAX_SAFE_INTEGER }))
        .sort((a, b) => a.place - b.place || a.index - b.index)
        .map(({ line }) => line)
    : lines;
  return new Map(order.map((line, index) => [line.entrant, index]));
}

/**
 * Orders two games stronger first: by their stronger side, then their weaker side (`rank` gives a side's rank, the
 * strongest lowest; none is weakest), then `tie`.
 */
function stronger<T>(
  sides: (game: T) => [number, number],
  tie: (a: T, b: T) => number,
): (a: T, b: T) => number {
  return (a, b) => {
    const [x, y] = [sides(a), sides(b)].map(([w, k]) => [Math.min(w, k), Math.max(w, k)]);
    return x[0] - y[0] || x[1] - y[1] || tie(a, b);
  };
}

const NONE = Number.MAX_SAFE_INTEGER;

/** The stronger side of a game of the tournament, by `ranks` (from `strength`): its entrant. */
export function strongerOf(game: Pairing, ranks: Map<string, number>): string | null {
  const rank = (entrant: string | null | undefined) => (entrant ? (ranks.get(entrant) ?? NONE) : NONE);
  if (!game.white && !game.black) {
    return null;
  }
  return rank(game.white) <= rank(game.black) ? (game.white ?? null) : (game.black ?? null);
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
 * - `stop` once the tournament no longer runs, or the game on screen has ended and the target has no game left;
 *   with `notice` when the page saw the game on screen being played, so that it tells why following ends;
 * - `wait` while the game on screen is played, while no game fits yet, or when the page never saw the game on
 *   screen being played and the target was not chosen on it; with the follow to keep (`seen` kept up to
 *   date while the game on screen is played);
 * - `go` to a game: for "next" one that started fresh after the game on screen ended (not the replacement of
 *   an interrupted game), for "any" the first other game being played, for an engine its game being played. For
 *   "any" and an engine a game that started fresh comes first, since it waits for the page (ADR 0025) while one
 *   that was already being played does not; such an older game is taken only `SETTLE_MS` after the page saw the
 *   game on screen end, because the game that follows it starts a moment after its result arrives.
 */
export function step(
  view: TournamentView,
  current: string,
  follow: Follow,
  now: number = Date.now(),
  ranks: Map<string, number> = strength(view),
): { action: 'stop'; notice: boolean } | { action: 'wait'; follow: Follow } | { action: 'go'; gameId: string } {
  // On the tournament's page there is no game to see being played: what plays now is not new for "next".
  const fresh = current === TOURNAMENT_PAGE ? playingIds(view, current) : null;
  const waiting: Follow =
    follow.from === current ? follow : { ...follow, from: current, seen: fresh, to: null, endedAt: undefined };
  if (waiting.to && view.status === 'running') {
    // Chosen once per switch: a change of the lead meanwhile does not change it (F49).
    return { action: 'go', gameId: waiting.to };
  }
  if (view.status === 'registering' || unpaired(view)) {
    // Chosen before the start, or started without its games yet: the first fitting game is new.
    return { action: 'wait', follow: { ...waiting, seen: waiting.seen ?? [] } };
  }
  if (view.status !== 'running') {
    return { action: 'stop', notice: waiting.seen != null };
  }
  const playing = playingIds(view, current);
  if (!ended(view, current)) {
    return { action: 'wait', follow: { ...waiting, seen: playing, endedAt: undefined } };
  }
  const { seen } = waiting;
  if (seen == null) {
    return { action: 'wait', follow: waiting };
  }
  const { target } = follow;
  const byId = (id: string) => view.games.find((game) => game.gameId === id)!;
  const byBoard = (a: string, b: string) => {
    const [x, y] = [byId(a), byId(b)];
    return x.round - y.round || x.board - y.board || x.game - y.game;
  };
  const rank = (entrant: string | null | undefined) => (entrant ? (ranks.get(entrant) ?? NONE) : NONE);
  // The strongest by its sides' strength (F49), every other target by round, board and game.
  const order =
    target.kind === 'strongest'
      ? stronger<string>((id) => [rank(byId(id).white), rank(byId(id).black)], byBoard)
      : byBoard;
  const isNew = (id: string) => !seen.includes(id);
  const fits = (id: string) => {
    switch (target.kind) {
      case 'next':
        return isNew(id) && !byId(id).resume;
      case 'engine':
        return involves(byId(id), target.entrant);
      case 'site':
        // the site is followed by `stepSite`, never here
        return false;
      default:
        return true;
    }
  };
  // By round, board and game, so that "next" from the start always opens 1.1.1.
  const fitting = [...playing].sort(order).filter(fits);
  const endedAt = waiting.endedAt ?? now;
  const next = fitting.find(isNew) ?? (target.kind !== 'next' && now - endedAt >= SETTLE_MS ? fitting[0] : undefined);
  if (next) {
    return { action: 'go', gameId: next };
  }
  if (fitting.length > 0) {
    // Only games that were already being played: a moment for the one that starts now, which waits for the page.
    return { action: 'wait', follow: { ...waiting, endedAt } };
  }
  return hasGames(view, current, target) ? { action: 'wait', follow: waiting } : { action: 'stop', notice: true };
}

/**
 * The next step of following the strongest engine on the site (F49), given the site's running games of the variant
 * strongest first (`games`, null until the page has them), the game on screen and whether it is still being played
 * (`playingOnScreen`, from its tournament: a game without a ranked side is not among `games`): as `step` does for a
 * tournament, but across tournaments and without an end. While the game on screen is played it waits and keeps
 * `seen`; once it has ended, it goes to the strongest game that started since, else after `SETTLE_MS` to the
 * strongest game being played, else it waits until one is played. A game once chosen stays chosen.
 */
export function stepSite(
  games: StrongGame[] | null,
  current: string,
  follow: Follow,
  now: number = Date.now(),
  playingOnScreen = false,
): { action: 'wait'; follow: Follow } | { action: 'go'; gameId: string } {
  const waiting: Follow =
    follow.from === current ? follow : { ...follow, from: current, seen: null, to: null, endedAt: undefined, unseen: undefined };
  if (waiting.to) {
    return { action: 'go', gameId: waiting.to };
  }
  if (games == null) {
    return { action: 'wait', follow: waiting };
  }
  const ids = games.map((game) => game.game.gameId);
  const playing = ids.filter((id) => id !== current);
  if (waiting.unseen || (current === TOURNAMENT_PAGE && waiting.seen == null)) {
    // Chosen here: what plays now is not new.
    return { action: 'wait', follow: { ...waiting, seen: playing, unseen: undefined } };
  }
  if (current !== TOURNAMENT_PAGE && (playingOnScreen || ids.includes(current))) {
    return { action: 'wait', follow: { ...waiting, seen: playing, endedAt: undefined } };
  }
  const { seen } = waiting;
  if (seen == null) {
    return { action: 'wait', follow: waiting };
  }
  const endedAt = waiting.endedAt ?? now;
  const next = playing.find((id) => !seen.includes(id)) ?? (now - endedAt >= SETTLE_MS ? playing[0] : undefined);
  if (next) {
    return { action: 'go', gameId: next };
  }
  return { action: 'wait', follow: { ...waiting, endedAt } };
}

/** The stronger side of a site game: the one with the better place, white when equal. */
export function strongerSide(game: StrongGame): Color {
  const rank = (place: number | null) => place ?? NONE;
  return rank(game.game.white.place) <= rank(game.game.black.place) ? 'white' : 'black';
}

/** A side's place on the site in words: "#3 on the site", "provisional" added, or "not ranked". */
export function siteRankText(place: number | null, provisional: boolean): string {
  return place == null ? 'not ranked on the site' : `#${place} on the site${provisional ? ' · provisional' : ''}`;
}

/** The name of a follow of the site in the dropdown: with the variant when it is not standard chess. */
export function siteLabel(variant: Variant): string {
  return variant === 'standard' ? 'Strongest on the site' : 'Strongest on the site (Chess960)';
}

/**
 * How long, in ms, a follow to "any" or an engine waits for a game to start fresh before it goes to one that was
 * already being played: the result of the game on screen and the start of the next arrive one after the other.
 */
export const SETTLE_MS = 2000;

/**
 * How far the OK button of the countdown has moved from its own colours (0) to Unfollow's (1), `elapsed` seconds
 * into a countdown of `total`: it swings to and fro once in 5 s, and over the last 5 s it speeds up evenly to once
 * a second, so that it catches the eye even when one does not look at it.
 */
export function pulse(elapsed: number, total: number): number {
  const t = Math.min(Math.max(elapsed, 0), total);
  const ramp = Math.min(5, total);
  const late = Math.max(0, t - (total - ramp));
  // The phase is the integral of the frequency: 1/5 per second, then rising evenly to 1 over the ramp.
  const phase = t / 5 + (ramp > 0 ? ((1 - 1 / 5) * late * late) / (2 * ramp) : 0);
  return (1 - Math.cos(2 * Math.PI * phase)) / 2;
}

/** The page that follows: a game's (its id), or the tournament's own (`TOURNAMENT_PAGE`), which has no game on screen. */
export const TOURNAMENT_PAGE = '';

/**
 * Seconds the dialog counts down before it opens the game it follows into: the tournament's wait for followers
 * less 5 s, so that the page is there before the game gives up waiting, and at least 10 s to read it.
 */
export function countdownSeconds(view: TournamentView | number): number {
  const wait = typeof view === 'number' ? view : (view.settings.followWaitSeconds ?? 20);
  return Math.max(10, wait - 5);
}

/** An entrant as the follow dialogs name it: the name it is shown under in the tournament (F23). */
export function entrantName(view: TournamentView, entrant: string): string {
  return displayNames(view.entries)(entrant);
}

/** The side to move after the game's moves. */
function sideToMove(game: Pick<GameView, 'header' | 'moves'>): Color {
  const first: Color = game.header.startFen.split(' ')[1] === 'b' ? 'black' : 'white';
  return game.moves.length % 2 === 0 ? first : first === 'white' ? 'black' : 'white';
}

const other = (color: Color): Color => (color === 'white' ? 'black' : 'white');
const capital = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);

/**
 * How a game ended, in a sentence: "White wins on time after black's clock ran out.", "Drawn after black stalemates
 * white." Without the game's end, empty.
 */
export function endSentence(game: Pick<GameView, 'header' | 'moves' | 'end'>): string {
  const end = game.end;
  if (!end) {
    return '';
  }
  const why = end.reason ?? end.termination;
  if (end.interrupted) {
    return `Interrupted: ${why}. A replacement game continues it.`;
  }
  if (!end.result) {
    return `Not counted: ${why}.`;
  }
  const winner: Color | null = end.result === '1-0' ? 'white' : end.result === '0-1' ? 'black' : null;
  const verdict = winner ? `${capital(winner)} wins` : 'Drawn';
  const mover = sideToMove(game);
  if (end.termination === 'time forfeit') {
    const flagged = winner ? other(winner) : mover;
    const cannotMate = winner ? '' : `, and ${other(flagged)} cannot mate`;
    return `${verdict} on time after ${flagged}'s clock ran out${cannotMate}.`;
  }
  if (end.termination === 'adjudication') {
    return adjudicationSentence(verdict, winner, game.header.adjudication, why);
  }
  switch (end.reason) {
    case 'checkmate':
      return `${verdict} after ${other(mover)} mates ${mover}.`;
    case 'stalemate':
      return `${verdict} after ${other(mover)} stalemates ${mover}.`;
    case 'threefold repetition':
      return `${verdict} by threefold repetition.`;
    case 'fifty-move rule':
      return `${verdict} by the 50-move rule.`;
    case 'insufficient material':
      return `${verdict}: neither side can mate any more.`;
    default:
      return `${verdict}: ${why}.`;
  }
}

/** Why the adjudication rules (F15) ended a game, in the words of the rule of the game's tournament. */
function adjudicationSentence(verdict: string, winner: Color | null, rules: Adjudication | null | undefined, why: string): string {
  if (why.startsWith('draw rule:') && rules?.draw) {
    return `${verdict} by adjudication: both engines saw the position within ±${pawns(rules.draw.withinCp)} for ${rules.draw.moves} move${rules.draw.moves === 1 ? '' : 's'}.`;
  }
  if (why.startsWith('win rule:') && rules?.win && winner) {
    const moves = `${rules.win.moves} move${rules.win.moves === 1 ? '' : 's'}`;
    return rules.win.bothAgree
      ? `${verdict} by adjudication: both engines saw ${capital(winner)} ${pawns(rules.win.atLeastCp)} or more ahead for ${moves}.`
      : `${verdict} by adjudication: ${other(winner)}'s engine saw itself ${pawns(rules.win.atLeastCp)} or more behind for ${moves}.`;
  }
  const table = /^tablebase: (\w+), (.*)$/.exec(why);
  if (table) {
    return `${verdict} by adjudication: ${tableSentence(table[1], table[2])}.`;
  }
  if (why.startsWith('move limit:') && rules?.maxMoves != null) {
    return `${verdict} by adjudication: the game reached the move limit of ${rules.maxMoves} moves.`;
  }
  return `${verdict} by adjudication: ${why}.`;
}

/** What the tables (`material`, such as KRvKB) showed, from the server's verdict such as "draw, cursed win for white". */
function tableSentence(material: string, verdict: string): string {
  const shows = `the tablebase shows the position (${material}) as`;
  const win = /^win for (white|black)(, 50-move rule ignored)?$/.exec(verdict);
  if (win) {
    return `${shows} won for ${capital(win[1] as Color)}${win[2] ? ', the 50-move rule ignored' : ''}`;
  }
  const cursed = /^draw, cursed win for (white|black)$/.exec(verdict);
  if (cursed) {
    return `${shows} won for ${capital(cursed[1] as Color)}, but not within the 50-move rule`;
  }
  return verdict === 'draw' ? `${shows} drawn` : `tablebase, ${material}, ${verdict}`;
}

/**
 * What the page waits for, below the line of the dialog once the game on screen has ended; for the site, whether a
 * ranked engine plays at all (`sitePlaying`).
 */
export function waitingText(view: TournamentView, target: FollowTarget, sitePlaying = true): string {
  switch (target.kind) {
    case 'strongest':
      return 'You are following the strongest engine of this tournament into its next game as soon as it starts…';
    case 'site':
      return `${sitePlaying ? '' : 'No ranked engine plays right now. '}You are following the strongest engine on the site into its next game as soon as one starts…`;
    case 'engine':
      return `You are following ${entrantName(view, target.entrant)} into the next game as soon as it starts…`;
    case 'next':
      return 'You are following into the next game as soon as it starts…';
    case 'any':
      return 'You are following into the next game being played as soon as there is one…';
  }
}

/** Why following has ended, below the line of the dialog. */
export function stoppedText(view: TournamentView, target: FollowTarget): string {
  if (view.status !== 'running') {
    return 'The tournament has ended, and with it your follow.';
  }
  switch (target.kind) {
    case 'engine':
      return `${entrantName(view, target.entrant)} has no more games in this tournament, so your follow has ended.`;
    case 'next':
      return 'No more games start in this tournament, so your follow has ended.';
    case 'any':
    case 'strongest':
      return 'No more games are played in this tournament, so your follow has ended.';
    case 'site':
      return 'Your follow has ended.';
  }
}

/**
 * A side of a game in the follow dialog: the name it is shown under, `user · client`, and its place, points and
 * games in the tournament's standings now (`#3= · 4½ of 7`), empty before it has a line there.
 */
export function playerOf(view: TournamentView, entrant: string): { name: string; owner: string; standing: string } {
  const standing = view.standings.standings.find((line) => line.entrant === entrant);
  return {
    name: entrantName(view, entrant),
    owner: ownerLine(partsOf(entrant).client),
    standing: standing
      ? `#${standing.place}${standing.shared ? '=' : ''} · ${formatPoints(standing.points)} of ${standing.played}`
      : '',
  };
}
