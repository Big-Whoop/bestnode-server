import type { MouseEvent } from 'react';
import { LiveBoards } from '@/components/LiveBoards';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, useGames, usePolled } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { namedOf, ownerLine, shownNameOf } from '@/lib/names';
import { openingLabel } from '@/lib/openings';
import { navigate } from '@/lib/router';
import type { GameListEntry } from '@/lib/types';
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
        {header.variant === 'chess960' && (
          <span className="bg-muted text-muted-foreground mr-1.5 rounded px-1 align-[1px] text-[10px] font-semibold" title="Chess960">
            960
          </span>
        )}
        {shownNameOf(namedOf(header.white))} <span className="text-muted-foreground font-normal">({ownerLine(header.white.client)})</span> –{' '}
        {shownNameOf(namedOf(header.black))} <span className="text-muted-foreground font-normal">({ownerLine(header.black.client)})</span>
      </span>
      <span className="text-muted-foreground text-right tabular-nums">
        {formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs)}
      </span>
      <span className="text-muted-foreground tabular-nums sm:text-right" title={header.opening ? openingLabel(header.opening) : undefined}>
        {header.opening?.name ? `${header.opening.name} · ` : ''}
        {game.moves} moves
      </span>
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

/** Running games on top, then the finished ones; refreshed every 10 s. */
export function GameListPage() {
  const { running, finished, error } = useGames();
  const { data: tournaments } = usePolled(tournamentsApi.list, 10_000);
  const runningTournaments = (tournaments ?? []).filter((tournament) => tournament.status === 'running');
  return (
    <div className="flex flex-col gap-4">
      {error && <p className="rounded-md bg-danger/10 px-3 py-2 text-sm text-danger">{error}</p>}
      <LiveBoards kind="games" />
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
      <Section title="Running" games={running} empty="No game is running." />
      <Section title="Finished" games={finished} empty="No game has finished yet." />
    </div>
  );
}
