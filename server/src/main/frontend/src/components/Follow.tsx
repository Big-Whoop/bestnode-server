import { useEffect, useState } from 'react';
import { type Follow, type FollowTarget, ended, hasGames, keyOf, playingIds, step, targetOf } from '@/lib/follow';
import { shortNames } from '@/lib/names';
import { navigate } from '@/lib/router';
import type { TournamentView } from '@/lib/types';

const storageKey = (tournament: string) => `bestnode.follow.${tournament}`;

function load(tournament: string): Follow | null {
  try {
    const stored = window.sessionStorage.getItem(storageKey(tournament));
    return stored ? (JSON.parse(stored) as Follow) : null;
  } catch {
    return null;
  }
}

/**
 * The follow choice of a tournament, kept in the tab's session storage so that it outlasts the game page it
 * was made on, and the step it takes: once the game on screen is over it goes to the game the choice points
 * to, and it ends with the tournament or when the choice has no game left.
 */
export function useFollow(
  tournament: string,
  view: TournamentView | null,
  current: string,
): [Follow | null, (target: FollowTarget | null) => void] {
  const [follow, setFollow] = useState<Follow | null>(() => load(tournament));
  const save = (next: Follow | null) => {
    if (next) {
      window.sessionStorage.setItem(storageKey(tournament), JSON.stringify(next));
    } else {
      window.sessionStorage.removeItem(storageKey(tournament));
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
    } else if (next.action === 'go') {
      save({ target: follow.target, from: next.gameId, seen: null });
      navigate(`/games/${encodeURIComponent(next.gameId)}`);
    } else if (JSON.stringify(next.follow) !== JSON.stringify(follow)) {
      save(next.follow);
    }
  }, [view, current, follow]);
  // A target chosen here counts from now, also on a game that has already ended.
  const choose = (target: FollowTarget | null) =>
    save(target && view ? { target, from: current, seen: playingIds(view, current) } : null);
  return [follow, choose];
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
