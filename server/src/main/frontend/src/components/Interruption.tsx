import { useEffect, useState } from 'react';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, tournamentsApi, usePolled } from '@/lib/api';
import { formatDuration } from '@/lib/clock';
import { awayLeftMs } from '@/lib/gameState';
import { moveNumber } from '@/lib/positions';
import { resumableOf } from '@/lib/tournamentState';
import type { GameView } from '@/lib/types';

/** The Resume button of an interrupted game (F06); it shows the server's answer when it refuses. */
export function ResumeButton({ tournamentId, label, onResumed }: { tournamentId: string; label: string; onResumed?: () => void }) {
  const [state, setState] = useState<{ busy: boolean; failure: string | null }>({ busy: false, failure: null });
  const resume = () => {
    setState({ busy: true, failure: null });
    tournamentsApi
      .resume(tournamentId, label)
      .then(() => {
        setState({ busy: false, failure: null });
        onResumed?.();
      })
      .catch((problem: Error) => setState({ busy: false, failure: problem.message }));
  };
  return (
    <span className="inline-flex items-center gap-2">
      <Button className="h-7 px-2" disabled={state.busy} onClick={resume}>
        Resume
      </Button>
      {state.failure && <span className="text-xs text-red-700 dark:text-red-400">{state.failure}</span>}
    </span>
  );
}

/**
 * What a game page says about interruptions (F06): a side whose client is reconnecting, with the time the game
 * still waits for it; an interrupted game with where it stopped, the Resume button while it can be resumed, and
 * the replacement game; a replacement game with the game it continues. Nothing for any other game.
 */
export function GameInterruption({ id, view }: { id: string; view: GameView }) {
  const away = view.status === 'running' ? (view.away ?? []) : [];
  const interrupted = view.status === 'finished' && view.end?.interrupted === true;
  const continues = view.header.continues;
  const tournamentId = view.header.tournamentId;
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (away.length === 0) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 250);
    return () => window.clearInterval(timer);
  }, [away.length]);
  // The replacement game: stored once it ended, else the running game that continues this one.
  const lookUp = interrupted && !view.end?.continuedBy;
  const { data: running } = usePolled(() => (lookUp ? fetchGames('running') : Promise.resolve([])), lookUp ? 10_000 : null, [lookUp]);
  const { data: tournament, error } = usePolled(
    () => (lookUp && tournamentId ? tournamentsApi.get(tournamentId) : Promise.resolve(null)),
    lookUp && tournamentId ? 10_000 : null,
    [lookUp, tournamentId],
  );
  if (away.length === 0 && !interrupted && !continues) {
    return null;
  }
  const replacement = view.end?.continuedBy ?? running?.find((game) => game.header.continues === id)?.header.id ?? null;
  const resumable = tournament ? resumableOf(tournament, id) : null;
  const pairing = tournament?.games.find((game) => game.gameId === id);
  const continuesSoon = tournament?.status === 'running' && pairing?.status === 'interrupted' && pairing.resume?.ready === true;
  const stoppedAt = moveNumber(view.header.startFen, view.moves.length);
  return (
    <Card className="shrink-0">
      <CardContent className="flex flex-col gap-1 text-sm">
        {away.map((side) => (
          <p key={side.color} className="font-medium text-amber-700 dark:text-amber-400">
            {side.color === 'white' ? 'White' : 'Black'}'s client is reconnecting · {formatDuration(awayLeftMs(side, now))} left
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
        {interrupted && !replacement && resumable && tournamentId && (
          <div className="flex items-center gap-2">
            <span className="text-muted-foreground">Waits for a resume.</span>
            <ResumeButton tournamentId={tournamentId} label={resumable} />
          </div>
        )}
        {interrupted && !replacement && continuesSoon && (
          <p className="text-muted-foreground">Continues as soon as both clients can play.</p>
        )}
        {interrupted && !replacement && pairing?.status === 'forfeit' && (
          <p className="text-muted-foreground">Not continued: scored as a forfeit.</p>
        )}
        {error && <p className="text-xs text-red-700 dark:text-red-400">{error}</p>}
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
