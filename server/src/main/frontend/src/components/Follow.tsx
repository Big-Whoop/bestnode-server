import { type ReactNode, useEffect, useRef, useState } from 'react';
import { Button } from '@/components/ui/button';
import { fetchGame, followApi } from '@/lib/api';
import {
  type Follow,
  type FollowTarget,
  endSentence,
  ended,
  entrantName,
  goingText,
  hasGames,
  keyOf,
  playingIds,
  step,
  stoppedText,
  TOURNAMENT_PAGE,
  countdownSeconds,
  pulse,
  targetOf,
  waitingText,
} from '@/lib/follow';
import { entrantOf, shortNames } from '@/lib/names';
import { guardLeaving, navigate } from '@/lib/router';
import type { Color, GameResult, GameView, Pairing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

const storageKey = (tournament: string) => `bestnode.follow.${tournament}`;
/** Set once the page unfollowed on a tournament not started yet, so that it does not follow "next" by itself again. */
const offKey = (tournament: string) => `bestnode.follow.${tournament}.off`;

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

function load(tournament: string): Follow | null {
  try {
    const stored = window.sessionStorage.getItem(storageKey(tournament));
    return stored ? (JSON.parse(stored) as Follow) : null;
  } catch {
    return null;
  }
}

/** A dialog of the follow, shown once the game on screen has ended: waiting, going to a game, or stopped. */
export type FollowDialog =
  | { kind: 'waiting'; game: string }
  | { kind: 'going'; game: string; to: string }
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
    if (next) {
      window.sessionStorage.setItem(storageKey(tournament), JSON.stringify(next));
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
  useEffect(() => {
    if (!view || !follow) {
      return;
    }
    const next = step(view, current, follow);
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
        save({ ...follow, to: next.gameId });
      }
    } else if (JSON.stringify(next.follow) !== JSON.stringify(follow)) {
      save(next.follow);
    }
  }, [view, current, follow]);
  const active = follow != null && (view?.status === 'running' || view?.status === 'registering');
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
  const waiting = active && current !== TOURNAMENT_PAGE && view?.status === 'running' && follow.from === current && follow.seen != null && view != null && ended(view, current);
  const dialog: FollowDialog | null = stopped
    ? { kind: 'stopped', game: stopped.game, target: stopped.target }
    : waiting && follow.to
      ? { kind: 'going', game: current, to: follow.to }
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
      save(target && view ? { target, from: current, seen: playingIds(view, current), to: null } : null);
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
  const running = view.status === 'running' || view.status === 'registering';
  const entrants = view.entries.filter((entry) => entry.status !== 'removed').map((entry) => entry.id);
  const name = shortNames(entrants);
  const option = (target: FollowTarget, label: string) => (
    <option key={keyOf(target)} value={keyOf(target)} disabled={!hasGames(view, current, target)}>
      {label}
    </option>
  );
  const waiting = follow && running && follow.from === current && follow.seen != null && ended(view, current);
  const label = current === TOURNAMENT_PAGE && view.status === 'registering' ? 'Follow from the start' : 'Follow';
  return (
    <label className="flex min-w-0 items-center gap-2 text-sm">
      <span className="text-muted-foreground shrink-0">{label}</span>
      <select
        className={select}
        value={follow && running ? keyOf(follow.target) : ''}
        disabled={!running}
        title={
          waiting
            ? 'Waiting for a game to switch to'
            : current === TOURNAMENT_PAGE
              ? 'Opens the chosen game as soon as it is played'
              : 'Switches to the chosen game once this game has ended'
        }
        onChange={(event) => onChange(targetOf(event.target.value))}
      >
        {follow && running ? <option value="">Unfollow</option> : <option value="" disabled hidden>Choose a game…</option>}
        {option({ kind: 'next' }, 'Next starting')}
        {option({ kind: 'any' }, 'Any running')}
        {entrants.map((entrant) => option({ kind: 'engine', entrant }, name(entrant)))}
      </select>
      {waiting && <span className="text-muted-foreground truncate text-xs">waiting…</span>}
    </label>
  );
}

const dialogClass =
  'bg-card text-card-foreground m-auto w-[min(28rem,calc(100vw-2rem))] rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70';

/** A modal dialog, open while it is rendered; Escape does what `onCancel` does instead of closing it. */
export function Modal({ label, onCancel, children }: { label: string; onCancel: () => void; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    if (element && !element.open) {
      element.showModal();
      // showModal focuses the first button; Enter should mean the default one.
      element.querySelector<HTMLButtonElement>('[data-default]')?.focus();
    }
    return () => element?.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      className={dialogClass}
      aria-label={label}
      onCancel={(event) => {
        event.preventDefault();
        onCancel();
      }}
    >
      <div className="flex flex-col gap-3 p-4 text-sm">{children}</div>
    </dialog>
  );
}

/** Counts down from `seconds` and then calls `onElapsed` once. */
function useCountdown(seconds: number, onElapsed: () => void): number {
  const [left, setLeft] = useState(seconds);
  const elapsed = useRef(onElapsed);
  elapsed.current = onElapsed;
  useEffect(() => {
    const until = Date.now() + seconds * 1000;
    const timer = window.setInterval(() => {
      const next = Math.max(0, Math.ceil((until - Date.now()) / 1000));
      setLeft(next);
      if (next === 0) {
        window.clearInterval(timer);
        elapsed.current();
      }
    }, 200);
    return () => window.clearInterval(timer);
  }, [seconds]);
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
 * One game as a small table: its label, then each side with the colour it plays, the engine's name large, and for
 * a game that has ended its score with won, lost or draw; the followed engine is marked.
 */
function GameCard({
  view,
  pairing,
  label,
  result,
  followed,
}: {
  view: TournamentView;
  pairing: Pairing;
  label: string;
  result?: GameResult | null;
  followed: string | null;
}) {
  const side = (color: Color) => {
    const entrant = pairing[color] ?? '';
    const score = result ? scoreOf(result, color) : null;
    const isFollowed = entrant === followed;
    return (
      <div
        className={cn(
          'flex items-center gap-2 rounded-md px-2 py-1.5',
          isFollowed && 'bg-primary/15 ring-primary ring-1',
          score === '0' && 'text-muted-foreground',
        )}
      >
        <span
          className={cn(
            'inline-block h-3 w-3 shrink-0 rounded-full border border-border',
            color === 'white' ? 'bg-[var(--bar-white-background)]' : 'bg-[var(--bar-black-background)]',
          )}
          title={color}
        />
        <span className={cn('min-w-0 flex-1 truncate text-base', score === '0' ? 'font-medium line-through' : 'font-semibold')} title={entrant}>
          {entrantName(view, entrant)}
        </span>
        {isFollowed && <span className="text-primary shrink-0 text-xs font-semibold uppercase">following</span>}
        {score && (
          <span
            className={cn(
              'shrink-0 rounded px-1.5 text-xs font-semibold uppercase',
              score === '1' && 'bg-success text-primary-foreground',
              score === '0' && 'bg-muted-foreground text-card',
              score === '½' && 'bg-muted text-foreground',
            )}
          >
            {score} {score === '1' ? 'won' : score === '0' ? 'lost' : 'draw'}
          </span>
        )}
      </div>
    );
  };
  return (
    <div className="flex flex-col gap-1">
      <div className="text-muted-foreground text-xs">{label}</div>
      <div className="border-border flex flex-col gap-0.5 rounded-md border p-1">
        {side('white')}
        {side('black')}
      </div>
    </div>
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
  const label = named ? `Game ${labelOf(named)} has ended` : `Game ${stored?.header.round ?? ''} has ended`;
  const result = stored?.end?.result ?? (named?.outcome && named.outcome !== '0-0' ? named.outcome : null);
  return (
    <div className="flex flex-col gap-2">
      {pairing && <GameCard view={view} pairing={pairing} label={label} result={result} followed={followed} />}
      {stored && <p>{endSentence(stored)}</p>}
    </div>
  );
}

function Going({ control, view, to }: { control: FollowControl; view: TournamentView; to: string }) {
  const seconds = countdownSeconds(view);
  const left = useCountdown(seconds, control.ok);
  const ok = useRef<HTMLButtonElement>(null);
  usePulse(ok, seconds);
  const game = view.games.find((candidate) => candidate.gameId === to);
  const target = control.follow?.target;
  return (
    <>
      {game ? (
        <GameCard view={view} pairing={game} label={`Now following into game ${labelOf(game)}`} followed={followedOf(target)} />
      ) : (
        <p>You are now following the next game.</p>
      )}
      {game && target && <p className="text-muted-foreground">{goingText(view, target, game)}</p>}
      <div className="flex justify-end gap-2">
        <Button variant="outline" onClick={control.unfollow} title="Stay on this game and follow no more">
          Unfollow ({left})
        </Button>
        <Button ref={ok} className="transition-none" onClick={control.ok} data-default>
          OK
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
        <Modal key={dialog.kind} label="Follow" onCancel={dialog.kind === 'going' ? () => undefined : control.ok}>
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
              <p>{control.follow ? waitingText(view, control.follow.target) : ''}</p>
              <div className="flex justify-end gap-2">
                <Button variant="outline" onClick={control.unfollow}>
                  Unfollow
                </Button>
                <Button onClick={control.ok} data-default>
                  OK
                </Button>
              </div>
            </>
          )}
          {dialog.kind === 'going' && <Going key={dialog.to} control={control} view={view} to={dialog.to} />}
          {dialog.kind === 'stopped' && (
            <>
              <p>{stoppedText(view, dialog.target)}</p>
              <div className="flex justify-end">
                <Button onClick={control.ok} data-default>
                  OK
                </Button>
              </div>
            </>
          )}
        </Modal>
      )}
      {leaving && (
        <Modal label="End your follow" onCancel={leaving.stay}>
          <h2 className="font-semibold">End your follow?</h2>
          <p>You are following games of this tournament. Going to another page, or another game, ends your follow.</p>
          <div className="flex justify-end gap-2">
            <Button variant="outline" onClick={leaving.stay} data-default>
              Cancel
            </Button>
            <Button onClick={leaving.leave}>OK</Button>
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
