import { type MouseEvent, useState } from 'react';
import { ResumeButton } from '@/components/Interruption';
import { Link } from '@/components/Link';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, useGames, usePolled } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { navigate } from '@/lib/router';
import { labelOf, waitingForResume } from '@/lib/tournamentState';
import type { GameListEntry, TournamentView } from '@/lib/types';
import { TournamentRow } from '@/pages/TournamentListPage';

function open(event: MouseEvent, id: string) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) {
    return;
  }
  event.preventDefault();
  navigate(`/games/${encodeURIComponent(id)}`);
}

function Row({ game }: { game: GameListEntry }) {
  const { header } = game;
  const state =
    game.status === 'running'
      ? `${game.toMove === 'black' ? 'Black' : 'White'} to move`
      : game.end?.interrupted
        ? game.end.continuedBy
          ? 'interrupted · continued'
          : 'interrupted'
        : `${game.end?.result ?? 'not counted'} · ${game.end?.termination ?? ''}`;
  return (
    <a
      href={`/games/${encodeURIComponent(header.id)}`}
      onClick={(event) => open(event, header.id)}
      className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5 px-3 py-2 hover:bg-muted sm:grid-cols-[1fr_auto_auto_auto]"
    >
      <span className="min-w-0 truncate font-medium">
        {header.white.client} <span className="text-muted-foreground font-normal">({header.white.idName ?? header.white.engine})</span> –{' '}
        {header.black.client} <span className="text-muted-foreground font-normal">({header.black.idName ?? header.black.engine})</span>
      </span>
      <span className="text-muted-foreground text-right tabular-nums">
        {formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs)}
      </span>
      <span className="text-muted-foreground tabular-nums sm:text-right">{game.moves} moves</span>
      <span className="text-right">{state}</span>
    </a>
  );
}

function Section({ title, games, empty }: { title: string; games: GameListEntry[]; empty: string }) {
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{title}</h2>
        <span className="text-muted-foreground text-sm">{games.length}</span>
      </CardHeader>
      {games.length === 0 ? (
        <CardContent className="text-muted-foreground text-sm">{empty}</CardContent>
      ) : (
        <div className="divide-y divide-border text-sm">
          {games.map((game) => (
            <Row key={game.header.id} game={game} />
          ))}
        </div>
      )}
    </Card>
  );
}

/** The games of running tournaments that a lost client stopped, each with its Resume button (F06). */
function WaitingForResume({ tournaments, onResumed }: { tournaments: TournamentView[]; onResumed: () => void }) {
  const waiting = tournaments.flatMap((tournament) => waitingForResume(tournament).map((game) => ({ tournament, game })));
  if (waiting.length === 0) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Interrupted games</h2>
        <span className="text-muted-foreground text-sm">{waiting.length}</span>
      </CardHeader>
      <div className="divide-y divide-border text-sm">
        {waiting.map(({ tournament, game }) => (
          <div key={`${tournament.id}/${labelOf(game)}`} className="flex flex-wrap items-center gap-x-4 gap-y-1 px-3 py-2">
            <Link href={`/games/${encodeURIComponent(game.gameId!)}`} className="min-w-0 flex-1 truncate font-medium hover:underline">
              {game.white} – {game.black}
            </Link>
            <span className="text-muted-foreground">
              {tournament.settings.name} · {labelOf(game)}
              {game.resume?.reason ? ` · ${game.resume.reason}` : ''}
            </span>
            <ResumeButton tournamentId={tournament.id} label={labelOf(game)} onResumed={onResumed} />
          </div>
        ))}
      </div>
    </Card>
  );
}

/** Running games on top, then the finished ones; refreshed every 10 s. */
export function GameListPage() {
  const { running, finished, error } = useGames();
  const { data: tournaments } = usePolled(tournamentsApi.list, 10_000);
  const runningTournaments = (tournaments ?? []).filter((tournament) => tournament.status === 'running');
  const runningIds = runningTournaments.map((tournament) => tournament.id).join(',');
  const [reload, setReload] = useState(0);
  const { data: details } = usePolled(
    () => Promise.all(runningTournaments.map((tournament) => tournamentsApi.get(tournament.id))),
    10_000,
    [runningIds, reload],
  );
  return (
    <div className="flex flex-col gap-4">
      {error && <p className="rounded-md bg-red-600/10 px-3 py-2 text-sm text-red-700 dark:text-red-400">{error}</p>}
      {runningTournaments.length > 0 && (
        <Card>
          <CardHeader>
            <h2 className="font-semibold">Running tournaments</h2>
            <span className="text-muted-foreground text-sm">{runningTournaments.length}</span>
          </CardHeader>
          <div className="divide-y divide-border text-sm">
            {runningTournaments.map((tournament) => (
              <TournamentRow key={tournament.id} tournament={tournament} />
            ))}
          </div>
        </Card>
      )}
      <WaitingForResume tournaments={details ?? []} onResumed={() => setReload((count) => count + 1)} />
      <Section title="Running" games={running} empty="No game is running." />
      <Section title="Finished" games={finished} empty="No game has finished yet." />
    </div>
  );
}
