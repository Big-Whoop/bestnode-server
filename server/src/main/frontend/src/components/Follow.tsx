import { t } from '@/lib/i18n';
import { Rich } from '@/components/Rich';
import { useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { Modal } from '@/components/ui/modal';
import { fetchGame, followApi, rankingsApi, useStrongestStream } from '@/lib/api';
import {
  type Follow,
  type FollowTarget,
  endSentence,
  ended,
  hasGames,
  keyOf,
  playingIds,
  stoppedText,
  TOURNAMENT_PAGE,
  SETTLE_MS,
  countdownSeconds,
  playerOf,
  pulse,
  siteLabel,
  sitePlaces,
  siteRankText,
  step as stepTournament,
  stepSite,
  strength,
  strongerOf,
  strongerSide,
  targetOf,
  variantOf,
  waitingText,
} from '@/lib/follow';
import { displayNames, entrantOf, ownerLine, partsOf } from '@/lib/names';
import { guardLeaving, navigate } from '@/lib/router';
import type { Color, GameResult, GameView, Pairing, StrongGame, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

const storageKey = (tournament: string) => `bestnode.follow.${tournament}`;
/** Set once the page unfollowed on a tournament not started yet, so that it does not follow "next" by itself again. */
const offKey = (tournament: string) => `bestnode.follow.${tournament}.off`;
/** A follow of the site (F49), kept once for the tab, so that it carries over into the games of other tournaments. */
const SITE_KEY = 'bestnode.follow.site';

const isSite = (follow: Follow | null | undefined) => follow?.target.kind === 'site';

/** The follows of tournaments the tab keeps, which a follow of the site ends (F49). */
function tournamentFollowKeys(): string[] {
  const keys: string[] = [];
  for (let index = 0; index < window.sessionStorage.length; index++) {
    const key = window.sessionStorage.key(index);
    if (key && key.startsWith('bestnode.follow.') && key !== SITE_KEY && !key.endsWith('.off')) {
      keys.push(key);
    }
  }
  return keys;
}

/**
 * Tells the server what the page follows, so that games wait for it: only once it saw the game on screen being
 * played or has a game to go to, because before that it does not move on its own; nothing at all is a delete.
 */
function told(tournament: string, follow: Follow | null): void {
  if (!follow) {
    followApi.remove();
  } else if (follow.seen != null || follow.to) {
    followApi.put({ tournament, target: keyOf(follow.target), from: follow.from || null, to: follow.to ?? null });
  }
}

/** The tab's follow on a page of the tournament: its follow of the site if it has one, else the tournament's. */
function load(tournament: string): Follow | null {
  try {
    const stored = window.sessionStorage.getItem(SITE_KEY) ?? window.sessionStorage.getItem(storageKey(tournament));
    return stored ? (JSON.parse(stored) as Follow) : null;
  } catch {
    return null;
  }
}

/** A dialog of the follow, shown once the game on screen has ended: waiting, going to a game, or stopped. */
export type FollowDialog =
  | { kind: 'waiting'; game: string }
  | { kind: 'going'; game: string; to: string; site?: StrongGame }
  | { kind: 'stopped'; game: string; target: FollowTarget };

/** What `useFollow` offers the page: the follow, the choice, the dialog to show and what its buttons do. */
export interface FollowControl {
  follow: Follow | null;
  choose: (target: FollowTarget | null) => void;
  dialog: FollowDialog | null;
  /** OK on the dialog: close it while waiting, go now when going, close it when stopped. */
  ok: () => void;
  /** Unfollow on the dialog: stay on the game on screen and follow no more. */
  unfollow: () => void;
  /** A change of page the follow asks about, while following: Leave ends the follow and goes, Stay closes it. */
  leaving: { leave: () => void; stay: () => void } | null;
  /** While following the site (F49): its running games, strongest first, once the page has them. */
  siteGames: StrongGame[] | null;
  /** The entrants of the tournament from the strongest down (F49). */
  ranks: Map<string, number>;
}

/**
 * The follow choice of a tournament, kept in the tab's session storage so that it outlasts the game page it
 * was made on, and told to the server so that a game waits for it (ADR 0025). Once the game on screen is over it
 * shows the dialogs of the follow: the end of the game and the wait for the next, then the game it goes to, which
 * it opens after a countdown (the tournament's wait less 5 s, at least 10 s) or at OK, or that the follow has ended. While following, leaving the page asks first.
 */
export function useFollow(tournament: string, view: TournamentView | null, current: string): FollowControl {
  const [follow, setFollow] = useState<Follow | null>(() => load(tournament));
  const [stopped, setStopped] = useState<{ game: string; target: FollowTarget } | null>(null);
  const [dismissed, setDismissed] = useState<string | null>(null);
  const [leaving, setLeaving] = useState<{ path: string; leave: () => void } | null>(null);
  // The server learns of a follow kept from an earlier page as well.
  useEffect(() => {
    if (follow) {
      told(tournament, follow);
    }
  }, []);
  const save = (next: Follow | null, { tell = true }: { tell?: boolean } = {}) => {
    // A follow of the site and one of a tournament exclude each other (F49).
    if (isSite(next)) {
      tournamentFollowKeys().forEach((key) => window.sessionStorage.removeItem(key));
    } else {
      window.sessionStorage.removeItem(SITE_KEY);
    }
    if (next) {
      window.sessionStorage.setItem(isSite(next) ? SITE_KEY : storageKey(tournament), JSON.stringify(next));
    } else {
      window.sessionStorage.removeItem(storageKey(tournament));
    }
    if (tell) {
      told(tournament, next);
    }
    setFollow(next);
  };
  // A tournament not started yet follows "next" from its own page, which opens game 1.1.1 at the start.
  useEffect(() => {
    if (
      !follow &&
      view?.status === 'registering' &&
      current === TOURNAMENT_PAGE &&
      window.sessionStorage.getItem(offKey(tournament)) == null
    ) {
      save({ target: { kind: 'next' }, from: current, seen: [], to: null, auto: true });
    }
  }, [view?.status, current, follow]);
  // Steps once more when a follow that settles may go to a game that was already being played.
  const [settled, setSettled] = useState(0);
  useEffect(() => {
    if (follow?.endedAt == null) {
      return undefined;
    }
    const timer = window.setTimeout(() => setSettled((count) => count + 1), Math.max(0, follow.endedAt + SETTLE_MS - Date.now()) + 50);
    return () => window.clearTimeout(timer);
  }, [follow?.endedAt]);
  const site = follow?.target.kind === 'site' ? follow.target.variant : null;
  const siteGames = useStrongestStream(site);
  // Before anyone has played a counted game, the tournament's strongest is the strongest on the site (F49).
  const unplayed = view != null && view.standings.standings.every((line) => line.played === 0);
  const [places, setPlaces] = useState<Map<string, number> | null>(null);
  const placesVariant = follow?.target.kind === 'strongest' && unplayed && view ? variantOf(view) : null;
  useEffect(() => {
    if (!placesVariant) {
      return undefined;
    }
    let current = true;
    rankingsApi
      .ranking(placesVariant)
      .then((ranking) => current && setPlaces(sitePlaces(ranking)))
      // without the ranking, the order of the standings
      .catch(() => current && setPlaces(new Map()));
    return () => {
      current = false;
    };
  }, [placesVariant]);
  const ranks = view ? strength(view, places ?? new Map()) : new Map<string, number>();
  useEffect(() => {
    // Rank 1 before any counted game is the best on the site: not chosen before the ranking is there.
    if (!view || !follow || (placesVariant != null && places == null)) {
      return;
    }
    const next = isSite(follow)
      ? stepSite(siteGames, current, follow, Date.now(), !ended(view, current))
      : stepTournament(view, current, follow, Date.now(), ranks);
    if (next.action === 'stop') {
      save(null);
      if (next.notice) {
        setStopped({ game: current, target: follow.target });
      }
    } else if (next.action === 'go') {
      if (current === TOURNAMENT_PAGE) {
        // From the tournament's page straight into the game, without a dialog; only that game waits for the page.
        told(tournament, { ...follow, to: next.gameId });
        go(next.gameId);
      } else if (follow.to !== next.gameId) {
        save({ ...follow, to: next.gameId, toAt: Date.now() });
      }
    } else if (JSON.stringify(next.follow) !== JSON.stringify(follow)) {
      save(next.follow);
    }
  }, [view, current, follow, settled, siteGames, places]);
  // A follow of the site goes on when the tournament on screen ends (F49).
  const active = follow != null && (isSite(follow) || view?.status === 'running' || view?.status === 'registering');
  // A follow the page chose by itself does not hold anyone on the tournament's page.
  const guarded = active && !(follow.auto && current === TOURNAMENT_PAGE);
  useEffect(() => {
    if (!guarded) {
      return undefined;
    }
    return guardLeaving((path, leave) => setLeaving({ path, leave }));
  }, [guarded]);

  function go(to: string) {
    // The server keeps waiting for this page at `to` until the page has it open; the next page tells it the rest.
    save({ target: follow!.target, from: to, seen: null, to: null }, { tell: false });
    navigate(`/games/${encodeURIComponent(to)}`, { force: true });
  }
  // A follow of the site goes on after the tournament on screen has ended (F49).
  const onScreenEnded = view != null && (isSite(follow) || view.status === 'running') && ended(view, current);
  const waiting = active && current !== TOURNAMENT_PAGE && follow.from === current && follow.seen != null && onScreenEnded;
  const dialog: FollowDialog | null = stopped
    ? { kind: 'stopped', game: stopped.game, target: stopped.target }
    : waiting && follow.to
      ? { kind: 'going', game: current, to: follow.to, site: siteGames?.find((game) => game.game.gameId === follow.to) }
      : waiting && dismissed !== current
        ? { kind: 'waiting', game: current }
        : null;
  return {
    follow,
    // A target chosen here counts from now, also on a game that has already ended.
    choose: (target) => {
      setStopped(null);
      if (target) {
        window.sessionStorage.removeItem(offKey(tournament));
      } else {
        window.sessionStorage.setItem(offKey(tournament), '1');
      }
      save(
        target && view
          ? target.kind === 'site'
            ? { target, from: current, seen: null, to: null, unseen: true }
            : { target, from: current, seen: playingIds(view, current), to: null }
          : null,
      );
    },
    dialog,
    ok: () => {
      if (dialog?.kind === 'going') {
        go(dialog.to);
      } else if (dialog?.kind === 'stopped') {
        setStopped(null);
      } else {
        setDismissed(current);
      }
    },
    unfollow: () => {
      window.sessionStorage.setItem(offKey(tournament), '1');
      save(null);
    },
    siteGames,
    ranks,
    leaving: leaving && {
      leave: () => {
        setLeaving(null);
        save(null);
        leaving.leave();
      },
      stay: () => setLeaving(null),
    },
  };
}

const select =
  'h-8 min-w-0 rounded-md border border-border bg-background px-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-50';

/**
 * The follow dropdown: the next game that starts, any game being played, or one engine, and unfollow while following. Options without
 * a game left are greyed out; the dropdown is off once the tournament no longer runs.
 */
export function FollowSelect({
  view,
  current,
  follow,
  onChange,
}: {
  view: TournamentView;
  current: string;
  follow: Follow | null;
  onChange: (target: FollowTarget | null) => void;
}) {
  // A follow of the site goes on after the tournament on screen has ended, and can be ended here (F49).
  const playing = view.status === 'running' || view.status === 'registering';
  const running = playing || follow?.target.kind === 'site';
  // The site followed in another variant than this tournament's (F49): shown so that it can be ended here.
  const otherSite = follow?.target.kind === 'site' && follow.target.variant !== variantOf(view) ? follow.target : null;
  const present = view.entries.filter((entry) => entry.status !== 'removed');
  const entrants = present.map((entry) => entry.id);
  const name = displayNames(present);
  const option = (target: FollowTarget, label: string) => (
    <option key={keyOf(target)} value={keyOf(target)} disabled={(!playing && target.kind !== 'site') || !hasGames(view, current, target)}>
      {label}
    </option>
  );
  const waiting = follow && running && follow.from === current && follow.seen != null && ended(view, current);
  const label = current === TOURNAMENT_PAGE && view.status === 'registering' ? t('follow.fromStart') : t('follow.label');
  return (
    <label className="flex min-w-0 items-center gap-2 text-sm">
      <span className="text-muted-foreground shrink-0">{label}</span>
      <select
        className={select}
        value={follow && running ? keyOf(follow.target) : ''}
        disabled={!running}
        title={
          waiting
            ? t('follow.waitingTitle')
            : current === TOURNAMENT_PAGE
              ? t('follow.opensTitle')
              : t('follow.switchesTitle')
        }
        onChange={(event) => onChange(targetOf(event.target.value))}
      >
        {follow && running ? <option value="">{t('follow.unfollow')}</option> : <option value="" disabled hidden>{t('follow.choose')}</option>}
        {option({ kind: 'next' }, t('follow.next'))}
        {option({ kind: 'any' }, t('follow.any'))}
        {option({ kind: 'strongest' }, t('follow.strongest'))}
        {option({ kind: 'site', variant: variantOf(view) }, siteLabel(variantOf(view)))}
        {otherSite && option(otherSite, siteLabel(otherSite.variant))}
        {entrants.map((entrant) => option({ kind: 'engine', entrant }, name(entrant)))}
      </select>
      {waiting && <span className="text-muted-foreground truncate text-xs">{t('follow.waiting')}</span>}
    </label>
  );
}

/**
 * Counts down to `until` (ms since the epoch) and then calls `onElapsed` once; at once while the tab is hidden,
 * where the browser slows timers down to once a minute and nobody reads the dialog, so that the page is in the
 * game before it stops waiting for it.
 */
function useCountdown(until: number, onElapsed: () => void): number {
  const remaining = () => (document.hidden ? 0 : Math.max(0, Math.ceil((until - Date.now()) / 1000)));
  const [left, setLeft] = useState(remaining);
  const elapsed = useRef(onElapsed);
  elapsed.current = onElapsed;
  useEffect(() => {
    let done = false;
    const check = () => {
      const next = remaining();
      setLeft(next);
      if (next === 0 && !done) {
        done = true;
        window.clearInterval(timer);
        elapsed.current();
      }
    };
    const timer = window.setInterval(check, 200);
    document.addEventListener('visibilitychange', check);
    check();
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', check);
    };
  }, [until]);
  return left;
}

/**
 * Swings the background, text and border of the button `ref` between its own colours and those of an outline
 * button (Unfollow's) over a countdown of `seconds`, slowly at first and once a second at the end (`pulse`).
 */
function usePulse(ref: { current: HTMLButtonElement | null }, seconds: number): void {
  useEffect(() => {
    const start = performance.now();
    let frame = 0;
    const draw = (now: number) => {
      const button = ref.current;
      if (button) {
        const own = Math.round((1 - pulse((now - start) / 1000, seconds)) * 100);
        const mix = (mine: string, theirs: string) => `color-mix(in oklab, var(${mine}) ${own}%, var(${theirs}))`;
        button.style.backgroundColor = mix('--color-primary', '--color-background');
        button.style.color = mix('--color-primary-foreground', '--color-foreground');
        button.style.boxShadow = `inset 0 0 0 1px ${mix('--color-primary', '--color-border')}`;
      }
      frame = window.requestAnimationFrame(draw);
    };
    frame = window.requestAnimationFrame(draw);
    return () => window.cancelAnimationFrame(frame);
  }, [seconds]);
}

/** The followed entrant of a target, if it is an engine. */
const followedOf = (target: FollowTarget | undefined) => (target?.kind === 'engine' ? target.entrant : null);

/** What a side scored: 1, 0 or ½, from the game's result. */
function scoreOf(result: GameResult, color: Color): string | null {
  if (result === '1/2-1/2') {
    return '½';
  }
  if (result === '1-0' || result === '0-1') {
    return (result === '1-0') === (color === 'white') ? '1' : '0';
  }
  return null;
}

/**
 * One side of a game as a small player bar in the colour of its pieces: the name it is shown under, `user · client`
 * and its place in the standings now; for a game that has ended its score, large, on the side facing the other
 * player, so that the two scores meet in the middle as the clocks do on the game page. The followed engine is ringed.
 */
function Side({
  view,
  entrant,
  color,
  score,
  followed,
}: {
  view: TournamentView;
  entrant: string;
  color: Color;
  score: string | null;
  followed: boolean;
}) {
  const player = playerOf(view, entrant);
  const mirrored = color === 'black';
  return (
    <div
      className={cn(
        'player-bar flex min-w-0 items-stretch gap-2 rounded-lg p-2',
        mirrored && 'flex-row-reverse text-right',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
        followed && 'ring-primary ring-2',
      )}
      title={followed ? t('follow.followedSide', { side: t(`common.Side.${color}`) }) : t(`common.Side.${color}`)}
      data-side={color}
      data-followed={followed || undefined}
    >
      <div className="flex min-w-0 flex-1 flex-col gap-1">
        <span className="sr-only">{followed ? `${t('follow.followedSide', { side: t(`common.Side.${color}`) })}:` : `${t(`common.Side.${color}`)}:`}</span>
        <span className={cn('truncate text-base leading-tight font-semibold', score === '0' && 'text-muted-foreground line-through')}>{player.name}</span>
        <span className="text-muted-foreground truncate text-xs" title={partsOf(entrant).client ?? undefined}>
          {player.owner || '\u00a0'}
        </span>
        <span className="text-muted-foreground truncate text-xs tabular-nums" title={t('follow.standingTitle')} data-standing>
          {player.standing || t('follow.notPlaced')}
        </span>
      </div>
      {score && (
        <div className="flex shrink-0 flex-col items-center justify-center gap-1">
          <span
            className={cn(
              'flex h-9 min-w-9 items-center justify-center rounded-md px-1.5 text-2xl leading-none font-semibold tabular-nums',
              score === '1' ? 'bg-success text-primary-foreground' : 'bg-muted',
              score === '0' && 'text-muted-foreground',
            )}
            data-score
          >
            {score}
          </span>
          <span className="text-muted-foreground text-[10px] uppercase">{score === '1' ? 'won' : score === '0' ? 'lost' : 'draw'}</span>
        </div>
      )}
    </div>
  );
}

/** One game: a heading, then White's and Black's bars side by side, the scores of a game that has ended between them. */
function GameCard({
  view,
  pairing,
  heading,
  result,
  followed,
}: {
  view: TournamentView;
  pairing: Pairing;
  heading: string;
  result?: GameResult | null;
  followed: string | null;
}) {
  const side = (color: Color) => {
    const entrant = pairing[color] ?? '';
    return <Side view={view} entrant={entrant} color={color} score={result ? scoreOf(result, color) : null} followed={entrant === followed} />;
  };
  return (
    <section className="flex flex-col gap-2">
      <h2 className="text-sm font-semibold">{heading}</h2>
      <div className="grid grid-cols-2 gap-1.5">
        {side('white')}
        {side('black')}
      </div>
    </section>
  );
}

const labelOf = (pairing: Pairing) => `${pairing.round}.${pairing.board}.${pairing.game}`;

/**
 * The game that ended: its players with who won and lost, and, once loaded, how it ended. A game the rounds no
 * longer name (an interrupted one, continued by a replacement) is shown with the players of its own header.
 */
function EndedGame({ view, game, followed }: { view: TournamentView; game: string; followed: string | null }) {
  const [stored, setStored] = useState<GameView | null>(null);
  useEffect(() => {
    let current = true;
    fetchGame(game)
      .then((loaded) => current && setStored(loaded))
      .catch(() => undefined);
    return () => {
      current = false;
    };
  }, [game]);
  const named = view.games.find((candidate) => candidate.gameId === game);
  const pairing: Pairing | undefined =
    named ??
    (stored
      ? ({
          ...view.games[0],
          white: entrantOf(stored.header.white),
          black: entrantOf(stored.header.black),
          round: 0,
        } as Pairing)
      : undefined);
  const label = t('follow.ended', { label: named ? labelOf(named) : (stored?.header.round ?? '') });
  const result = stored?.end?.result ?? (named?.outcome && named.outcome !== '0-0' ? named.outcome : null);
  return (
    <div className="flex flex-col gap-2">
      {pairing && <GameCard view={view} pairing={pairing} heading={label} result={result} followed={followed} />}
      {stored && <p className="text-muted-foreground">{endSentence(stored)}</p>}
    </div>
  );
}

/** One side of a game of the site (F49): its name, `user · client` and its place on the site. */
function SiteSide({ side, color, followed }: { side: StrongGame['game']['white']; color: Color; followed: boolean }) {
  return (
    <div
      className={cn(
        'player-bar flex min-w-0 flex-col gap-1 rounded-lg p-2',
        color === 'black' && 'text-right',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
        followed && 'ring-primary ring-2',
      )}
      title={followed ? t('follow.strongerSide', { side: t(`common.Side.${color}`) }) : t(`common.Side.${color}`)}
      data-side={color}
      data-followed={followed || undefined}
    >
      <span className="sr-only">{t('follow.sideLabel', { side: followed ? t('follow.strongerSide', { side: t(`common.Side.${color}`) }) : t(`common.Side.${color}`) })}</span>
      <span className="truncate text-base leading-tight font-semibold">{side.name}</span>
      <span className="text-muted-foreground truncate text-xs" title={side.client}>
        {ownerLine(side.client) || '\u00a0'}
      </span>
      <span className="text-muted-foreground truncate text-xs tabular-nums" title={t('follow.siteRankTitle')} data-site-rank>
        {siteRankText(side.place, side.provisional)}
      </span>
    </div>
  );
}

/** A game of the site to follow into (F49): its tournament when it is another, then White's and Black's bars. */
function SiteGameCard({ game, tournament }: { game: StrongGame; tournament: string }) {
  const stronger = strongerSide(game);
  return (
    <section className="flex flex-col gap-2">
      <h2 className="text-sm font-semibold">{t('follow.into', { label: String(game.game.round) })}</h2>
      {game.game.tournament !== tournament && (
        <p className="text-muted-foreground text-sm" data-other-tournament>
          <Rich
            k="follow.inTournament"
            params={{ tournament: game.game.tournamentName ?? t('follow.anotherTournament') }}
            tags={{ name: (text) => <span className="text-foreground font-medium">{text}</span> }}
          />
        </p>
      )}
      <div className="grid grid-cols-2 gap-1.5">
        <SiteSide side={game.game.white} color="white" followed={stronger === 'white'} />
        <SiteSide side={game.game.black} color="black" followed={stronger === 'black'} />
      </div>
    </section>
  );
}

function Going({ control, view, to, site: listed }: { control: FollowControl; view: TournamentView; to: string; site?: StrongGame }) {
  // The game of the site as it was chosen, also once it is no longer in the list (it ended, or the list changed).
  const [site, setSite] = useState(listed);
  useEffect(() => {
    if (listed) {
      setSite(listed);
    }
  }, [listed]);
  // From when the page saw the game start, kept with the follow, so that a reload does not start the countdown again;
  // a game of the site waits as long as its own tournament says (F49).
  const [until] = useState(
    () => (control.follow?.toAt ?? Date.now()) + countdownSeconds(site ? site.followWaitSeconds : view) * 1000,
  );
  const [seconds] = useState(() => Math.max(1, Math.ceil((until - Date.now()) / 1000)));
  const left = useCountdown(until, control.ok);
  const ok = useRef<HTMLButtonElement>(null);
  usePulse(ok, seconds);
  const game = view.games.find((candidate) => candidate.gameId === to);
  const target = control.follow?.target;
  const followed = target?.kind === 'strongest' && game ? strongerOf(game, control.ranks) : followedOf(target);
  return (
    <>
      {site ? (
        <SiteGameCard game={site} tournament={view.id} />
      ) : game ? (
        <GameCard view={view} pairing={game} heading={t('follow.into', { label: labelOf(game) })} followed={followed} />
      ) : (
        <p>{t('follow.nextGame')}</p>
      )}
      <div className="flex justify-end gap-2">
        <Button variant="outline" onClick={control.unfollow} title={t('follow.stayTitle')}>
          {t('follow.unfollowIn', { seconds: left })}
        </Button>
        <Button ref={ok} className="transition-none" onClick={control.ok} data-default>
          {t('common.ok')}
        </Button>
      </div>
    </>
  );
}

/**
 * The dialogs of the follow: once the game on screen has ended, its result and what the page waits for (OK closes,
 * Unfollow stops); once the game to follow into has started, it with a countdown on Unfollow, after which or at OK
 * the page opens it; when the follow has no game left, why, with OK alone. And while following, before the page is
 * left, that leaving ends the follow.
 */
export function FollowDialogs({ control, view }: { control: FollowControl; view: TournamentView }) {
  const { dialog, leaving } = control;
  const rule = <hr className="border-border" />;
  return (
    <>
      {dialog && (
        <Modal key={dialog.kind} label={t('follow.label')} wide onCancel={dialog.kind === 'going' ? () => undefined : control.ok}>
          {dialog.game !== TOURNAMENT_PAGE && (
            <>
              <EndedGame
                view={view}
                game={dialog.game}
                followed={followedOf(dialog.kind === 'stopped' ? dialog.target : control.follow?.target)}
              />
              {rule}
            </>
          )}
          {dialog.kind === 'waiting' && (
            <>
              <p>{control.follow ? waitingText(view, control.follow.target, (control.siteGames?.length ?? 0) > 0) : ''}</p>
              <div className="flex justify-end gap-2">
                <Button variant="outline" onClick={control.unfollow}>
                  {t('follow.unfollow')}
                </Button>
                <Button onClick={control.ok} data-default>
                  {t('common.ok')}
                </Button>
              </div>
            </>
          )}
          {dialog.kind === 'going' && <Going key={dialog.to} control={control} view={view} to={dialog.to} site={dialog.site} />}
          {dialog.kind === 'stopped' && (
            <>
              <p>{stoppedText(view, dialog.target)}</p>
              <div className="flex justify-end">
                <Button onClick={control.ok} data-default>
                  {t('common.ok')}
                </Button>
              </div>
            </>
          )}
        </Modal>
      )}
      {leaving && (
        <Modal label={t('follow.endTitle')} onCancel={leaving.stay}>
          <h2 className="font-semibold">{t('follow.endQuestion')}</h2>
          <p>{t(isSite(control.follow) ? 'follow.endTextSite' : 'follow.endText')}</p>
          <div className="flex justify-end gap-2">
            <Button variant="outline" onClick={leaving.stay} data-default>
              {t('common.cancel')}
            </Button>
            <Button onClick={leaving.leave}>{t('common.ok')}</Button>
          </div>
        </Modal>
      )}
    </>
  );
}

/**
 * The follow dropdown of a tournament's own page, before the start or while it runs: as soon as a game the choice
 * points to is played, the page opens it, and the game waits for the page as it does for a follow from a game.
 */
export function TournamentFollow({ view }: { view: TournamentView }) {
  const control = useFollow(view.id, view, TOURNAMENT_PAGE);
  if (view.status !== 'registering' && view.status !== 'running') {
    return null;
  }
  return (
    <>
      <FollowSelect view={view} current={TOURNAMENT_PAGE} follow={control.follow} onChange={control.choose} />
      <FollowDialogs control={control} view={view} />
    </>
  );
}

/**
 * The follow dropdown of a tournament on the list of tournaments. The server keeps one follow per page, so a choice
 * here is stored as the tournament's page would store it and opens that page, which follows from there; the list
 * itself follows nothing and so never leaves on its own.
 */
export function ListedFollow({ view }: { view: TournamentView }) {
  if (view.status !== 'running') {
    return null;
  }
  const choose = (target: FollowTarget | null) => {
    if (!target) {
      return;
    }
    window.sessionStorage.removeItem(offKey(view.id));
    const follow: Follow = { target, from: TOURNAMENT_PAGE, seen: playingIds(view, TOURNAMENT_PAGE), to: null };
    window.sessionStorage.setItem(storageKey(view.id), JSON.stringify(follow));
    navigate(`/tournaments/${encodeURIComponent(view.id)}`);
  };
  return <FollowSelect view={view} current={TOURNAMENT_PAGE} follow={null} onChange={choose} />;
}
