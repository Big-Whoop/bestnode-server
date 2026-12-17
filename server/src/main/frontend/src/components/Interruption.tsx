import { useEffect } from 'react';
import { Link } from '@/components/Link';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, tournamentsApi, usePolled } from '@/lib/api';
import { moveNumber } from '@/lib/positions';
import { forgetInterrupted, sawInterrupted } from '@/lib/reconnect';
import { navigate } from '@/lib/router';
import type { GameView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The time of day of an instant, as hours and minutes. */
function timeOfDay(instant: string): string {
  return new Date(instant).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

/**
 * What a game page says about absences and interruptions: a side whose client is away, while the game goes on and
 * only its clock decides (F12); a game the server interrupted with where it stopped and the replacement game (F06);
 * a replacement game with the game it continues. Nothing for any other game.
 */
export function GameInterruption({ id, view }: { id: string; view: GameView }) {
  const away = view.status === 'running' ? (view.away ?? []) : [];
  const interrupted = view.status === 'finished' && view.end?.interrupted === true;
  const continues = view.header.continues;
  const tournamentId = view.header.tournamentId;
  // The replacement game: stored once it ended, else the running game that continues this one.
  const lookUp = interrupted && !view.end?.continuedBy;
  const { data: running } = usePolled(() => (lookUp ? fetchGames('running') : Promise.resolve([])), lookUp ? 10_000 : null, [lookUp]);
  const { data: tournament, error } = usePolled(
    () => (lookUp && tournamentId ? tournamentsApi.get(tournamentId) : Promise.resolve(null)),
    lookUp && tournamentId ? 10_000 : null,
    [lookUp, tournamentId],
  );
  const replacement = view.end?.continuedBy ?? running?.find((game) => game.header.continues === id)?.header.id ?? null;
  // A page that saw this game interrupted (and reloaded after the restart) moves on to the replacement game.
  useEffect(() => {
    if (interrupted && replacement && sawInterrupted(id)) {
      forgetInterrupted();
      navigate(`/games/${encodeURIComponent(replacement)}`);
    }
  }, [id, interrupted, replacement]);
  const held = view.status === 'running' ? view.held : null;
  if (away.length === 0 && !interrupted && !continues && !held) {
    return null;
  }
  const pairing = tournament?.games.find((game) => game.gameId === id);
  const continuesSoon = tournament?.status === 'running' && pairing?.status === 'interrupted';
  const stoppedAt = moveNumber(view.header.startFen, view.moves.length);
  return (
    <Card className="shrink-0">
      <CardContent className="flex flex-col gap-1 text-sm">
        {held && (
          <p className="rounded-md border border-warning/50 bg-warning/10 px-2 py-1 text-warning" data-held>
            Paused{held.since ? ` since ${timeOfDay(held.since)}` : ''} · the game continues when it is resumed and both engines are back
          </p>
        )}
        {away.map((side) => (
          <p key={side.color} className={cn('font-medium', held ? 'text-warning' : 'text-danger')}>
            {side.color === 'white' ? 'White' : 'Black'}'s client is away since {timeOfDay(side.since)} ·{' '}
            {held ? 'the held game waits for it, its clock stands still' : 'its clock runs when it is to move'}
          </p>
        ))}
        {interrupted && (
          <p className="font-medium">
            Interrupted at move {stoppedAt.number}
            {view.end?.reason ? `: ${view.end.reason}` : ''}
          </p>
        )}
        {interrupted && replacement && (
          <p>
            Continued in{' '}
            <Link className="underline" href={`/games/${encodeURIComponent(replacement)}`}>
              the replacement game
            </Link>
          </p>
        )}
        {interrupted && !replacement && continuesSoon && (
          <p className="text-muted-foreground">Continues as soon as both clients can play.</p>
        )}
        {interrupted && !replacement && pairing?.status === 'forfeit' && (
          <p className="text-muted-foreground">Not continued: scored as a forfeit.</p>
        )}
        {error && <p className="text-xs text-danger">{error}</p>}
        {continues && (
          <p>
            Continues{' '}
            <Link className="underline" href={`/games/${encodeURIComponent(continues)}`}>
              the interrupted game
            </Link>
          </p>
        )}
      </CardContent>
    </Card>
  );
}
