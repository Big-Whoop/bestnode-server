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
  targetOf,
  waitingText,
} from '@/lib/follow';
import { shortNames } from '@/lib/names';
import { guardLeaving, navigate } from '@/lib/router';
import type { GameView, TournamentView } from '@/lib/types';

const storageKey = (tournament: string) => `bestnode.follow.${tournament}`;

/**
 * Tells the server what the page follows, so that games wait for it: only once it saw the game on screen being
 * played or has a game to go to, because before that it does not move on its own; nothing at all is a delete.
 */
function told(tournament: string, follow: Follow | null): void {
  if (!follow) {
    followApi.remove();
  } else if (follow.seen != null || follow.to) {
    followApi.put({ tournament, target: keyOf(follow.target), from: follow.from, to: follow.to ?? null });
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
 * it opens after 5 s or at OK, or that the follow has ended. While following, leaving the page asks first.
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
      if (follow.to !== next.gameId) {
        save({ ...follow, to: next.gameId });
      }
    } else if (JSON.stringify(next.follow) !== JSON.stringify(follow)) {
      save(next.follow);
    }
  }, [view, current, follow]);
  const active = follow != null && view?.status === 'running';
  useEffect(() => {
    if (!active) {
      return undefined;
    }
    return guardLeaving((path, leave) => setLeaving({ path, leave }));
  }, [active]);

  const go = (to: string) => {
    // The server keeps waiting for this page at `to` until the page has it open; the next page tells it the rest.
    save({ target: follow!.target, from: to, seen: null, to: null }, { tell: false });
    navigate(`/games/${encodeURIComponent(to)}`, { force: true });
  };
  const waiting = active && follow.from === current && follow.seen != null && view != null && ended(view, current);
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
    unfollow: () => save(null),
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
  const running = view.status === 'running';
  const entrants = view.entries.filter((entry) => entry.status !== 'removed').map((entry) => entry.id);
  const name = shortNames(entrants);
  const option = (target: FollowTarget, label: string) => (
    <option key={keyOf(target)} value={keyOf(target)} disabled={!hasGames(view, current, target)}>
      {label}
    </option>
  );
  const waiting = follow && running && follow.from === current && follow.seen != null && ended(view, current);
  return (
    <label className="flex min-w-0 items-center gap-2 text-sm">
      <span className="text-muted-foreground shrink-0">Follow</span>
      <select
        className={select}
        value={follow && running ? keyOf(follow.target) : ''}
        disabled={!running}
        title={waiting ? 'Waiting for a game to switch to' : 'Switches to the chosen game once this game has ended'}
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

/** Seconds the dialog counts down before it opens the game it follows into. */
export const SWITCH_SECONDS = 5;

const dialogClass =
  'bg-card text-card-foreground m-auto w-[min(26rem,calc(100vw-2rem))] rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70';

/** A modal dialog, open while it is rendered; Escape does what `onCancel` does instead of closing it. */
function Modal({ label, onCancel, children }: { label: string; onCancel: () => void; children: ReactNode }) {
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

/** The game that ended: its players and, once loaded, how it ended. */
function EndedGame({ view, game }: { view: TournamentView; game: string }) {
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
  const pairing = view.games.find((candidate) => candidate.gameId === game);
  const white = pairing?.white ? entrantName(view, pairing.white) : stored?.header.white.idName ?? stored?.header.white.engine ?? '';
  const black = pairing?.black ? entrantName(view, pairing.black) : stored?.header.black.idName ?? stored?.header.black.engine ?? '';
  return (
    <div className="flex flex-col gap-1">
      <h2 className="font-semibold">
        The game {white} vs. {black}
      </h2>
      <p>{stored ? endSentence(stored) : 'has ended.'}</p>
    </div>
  );
}

function Going({ control, view, to }: { control: FollowControl; view: TournamentView; to: string }) {
  const left = useCountdown(SWITCH_SECONDS, control.ok);
  const game = view.games.find((candidate) => candidate.gameId === to);
  return (
    <>
      <p>{game && control.follow ? goingText(view, control.follow.target, game) : 'You are now following the next game.'}</p>
      <div className="flex justify-end gap-2">
        <Button variant="outline" onClick={control.unfollow} title="Stay on this game and follow no more">
          Unfollow ({left})
        </Button>
        <Button onClick={control.ok} data-default>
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
          <EndedGame view={view} game={dialog.game} />
          {rule}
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
        <Modal label="Leave the game" onCancel={leaving.stay}>
          <h2 className="font-semibold">End your follow?</h2>
          <p>You are following games of this tournament. Going to another page ends your follow.</p>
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
