import { useState } from 'react';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, usePolled, useTournamentStream } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { navigate } from '@/lib/router';
import { allowedActions, formatPoints, gameResult, rounds, whyNotEnter } from '@/lib/tournamentState';
import type { EntryView, Pairing, TournamentView } from '@/lib/types';

const FORMATS = { 'round-robin': 'Round robin', 'double-round-robin': 'Double round robin' } as const;

function since(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  const minutes = Math.floor((Date.now() - Date.parse(iso)) / 60_000);
  return minutes < 1 ? 'just now' : `${minutes} min`;
}

function Settings({ view }: { view: TournamentView }) {
  const { settings } = view;
  const items = [
    FORMATS[settings.format],
    formatTimeControl(settings.initialMs, settings.incrementMs),
    `MultiPV ${settings.multiPv}`,
    settings.ponder ? 'Ponder on' : 'Ponder off',
    settings.access === 'closed' ? `Closed (${settings.allowedClients.join(', ') || 'nobody'})` : 'Open',
    settings.maxEntrants ? `at most ${settings.maxEntrants} entries` : null,
    `absence ${settings.absentTimeoutMs / 60_000} min`,
    settings.startFens.length > 0 ? `${settings.startFens.length} start positions` : null,
  ].filter(Boolean);
  return <p className="text-muted-foreground text-xs">{items.join(' · ')}</p>;
}

function Entries({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>, confirm?: string) => void }) {
  const actions = allowedActions(view.status, view.entries.length);
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Entries</h2>
        <span className="text-muted-foreground text-sm">{view.entries.filter((entry) => entry.status === 'active').length}</span>
      </CardHeader>
      {view.entries.length === 0 && <CardContent className="text-muted-foreground text-sm">No entry yet.</CardContent>}
      <div className="divide-y divide-border text-sm">
        {view.entries.map((entry: EntryView) => (
          <div key={entry.client} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2">
            <span
              className={`h-2 w-2 rounded-full ${entry.connected ? 'bg-green-600' : 'bg-zinc-400'}`}
              title={entry.connected ? 'connected' : 'not connected'}
            />
            <span className="font-medium">{entry.client}</span>
            <span className="text-muted-foreground">{entry.engineIdName ?? ''}</span>
            {entry.absentSince && <span className="text-amber-700 dark:text-amber-400">absent {since(entry.absentSince)}</span>}
            {entry.status === 'withdrawn' && (
              <span className="text-red-700 dark:text-red-400">withdrawn: {entry.withdrawnReason}</span>
            )}
            <span className="flex-1" />
            {actions.includes('remove') && (
              <Button variant="ghost" onClick={() => act(() => tournamentsApi.leave(view.id, entry.client))}>
                Remove
              </Button>
            )}
            {actions.includes('withdraw') && entry.status === 'active' && (
              <Button
                variant="ghost"
                onClick={() =>
                  act(
                    () => tournamentsApi.leave(view.id, entry.client),
                    `Withdraw ${entry.client}? Its remaining games are lost.`,
                  )
                }
              >
                Withdraw
              </Button>
            )}
          </div>
        ))}
      </div>
    </Card>
  );
}

function Enter({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>) => void }) {
  const { data: clients } = usePolled(tournamentsApi.clients, 5_000, [view.id]);
  const candidates = (clients ?? []).filter((client) => !view.entries.some((entry) => entry.client === client.name));
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Enter a client</h2>
      </CardHeader>
      {candidates.length === 0 && (
        <CardContent className="text-muted-foreground text-sm">No other client is known. Start a client to enter it.</CardContent>
      )}
      <div className="divide-y divide-border text-sm">
        {candidates.map((client) => {
          const reason = whyNotEnter(client, view);
          return (
            <div key={client.name} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2">
              <span className="font-medium">{client.name}</span>
              <span className="text-muted-foreground">{client.engineIdName ?? ''}</span>
              <span className="flex-1" />
              {reason ? (
                <span className="text-muted-foreground text-xs">{reason}</span>
              ) : (
                <Button variant="outline" onClick={() => act(() => tournamentsApi.enter(view.id, client.name))}>
                  Enter
                </Button>
              )}
            </div>
          );
        })}
      </div>
    </Card>
  );
}

function StandingsTable({ view }: { view: TournamentView }) {
  const { standings, crosstable } = view.standings;
  if (standings.length === 0) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Standings</h2>
      </CardHeader>
      <div className="overflow-x-auto">
        <table className="w-full text-sm whitespace-nowrap tabular-nums">
          <thead className="text-muted-foreground text-xs">
            <tr className="border-b border-border">
              <th className="px-3 py-1 text-left">#</th>
              <th className="px-3 py-1 text-left">Entry</th>
              <th className="px-2 py-1 text-right">Pts</th>
              <th className="px-2 py-1 text-right" title="Sonneborn-Berger">SB</th>
              <th className="px-2 py-1 text-right">Wins</th>
              <th className="px-2 py-1 text-right">Games</th>
              {crosstable.map((row, index) => (
                <th key={row.client} className="px-2 py-1 text-center" title={row.client}>
                  {index + 1}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {standings.map((standing, index) => {
              const row = crosstable.find((candidate) => candidate.client === standing.client);
              return (
                <tr key={standing.client} className="border-b border-border last:border-0">
                  <td className="px-3 py-1">{standing.shared ? `${standing.place}=` : standing.place}</td>
                  <td className={`px-3 py-1 font-medium ${standing.withdrawn ? 'text-muted-foreground line-through' : ''}`}>
                    {index + 1}. {standing.client}
                  </td>
                  <td className="px-2 py-1 text-right font-semibold">{formatPoints(standing.points)}</td>
                  <td className="px-2 py-1 text-right">{standing.sonnebornBerger.toFixed(2)}</td>
                  <td className="px-2 py-1 text-right">{standing.wins}</td>
                  <td className="px-2 py-1 text-right">{standing.played}</td>
                  {crosstable.map((opponent) => (
                    <td key={opponent.client} className="px-2 py-1 text-center">
                      {opponent.client === standing.client ? (
                        <span className="text-muted-foreground">×</span>
                      ) : (
                        (row?.results[opponent.client] ?? []).join(' ')
                      )}
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    </Card>
  );
}

function GameRow({ game }: { game: Pairing }) {
  const label = `${game.round}.${game.board}.${game.game}`;
  const players = game.white && game.black ? `${game.white} – ${game.black}` : `${game.white ?? game.black} (bye)`;
  const content = (
    <>
      <span className="text-muted-foreground w-12 tabular-nums">{label}</span>
      <span className="min-w-0 flex-1 truncate">{players}</span>
      <span className={game.status === 'playing' ? 'rounded bg-red-600 px-1.5 text-xs font-semibold text-white' : 'tabular-nums'}>
        {game.status === 'playing' ? 'live' : gameResult(game)}
      </span>
    </>
  );
  return game.gameId && (game.status === 'playing' || game.status === 'played') ? (
    <Link href={`/games/${encodeURIComponent(game.gameId)}`} className="flex items-center gap-3 px-3 py-1.5 hover:bg-muted">
      {content}
    </Link>
  ) : (
    <div className="flex items-center gap-3 px-3 py-1.5">{content}</div>
  );
}

function Rounds({ view }: { view: TournamentView }) {
  if (view.games.length === 0) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Rounds</h2>
        {view.games.some((game) => game.status === 'played') && (
          <a className="text-xs underline" href={`/api/tournaments/${encodeURIComponent(view.id)}/pgn`}>
            PGN
          </a>
        )}
      </CardHeader>
      <div className="grid gap-x-4 text-sm sm:grid-cols-2">
        {rounds(view.games).map(({ round, games }) => (
          <div key={round} className="py-1">
            <h3 className="text-muted-foreground px-3 text-xs font-semibold">Round {round}</h3>
            {games.map((game) => (
              <GameRow key={`${game.round}.${game.board}.${game.game}`} game={game} />
            ))}
          </div>
        ))}
      </div>
    </Card>
  );
}

/** One tournament, live: settings and actions, entries, standings with crosstable, and the rounds. */
export function TournamentPage({ id }: { id: string }) {
  const state = useTournamentStream(id);
  const [failure, setFailure] = useState<string | null>(null);
  const view = state.view;

  const act = (run: () => Promise<unknown>, confirmation?: string) => {
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    setFailure(null);
    run().catch((error: Error) => setFailure(error.message));
  };

  if (state.deleted) {
    return (
      <p className="text-muted-foreground p-4 text-sm">
        The tournament was deleted. <Link href="/tournaments" className="underline">All tournaments</Link>
      </p>
    );
  }
  if (!view) {
    return <p className="text-muted-foreground p-4 text-sm">{state.error ?? 'Loading the tournament…'}</p>;
  }
  const actions = allowedActions(view.status, view.entries.length);
  return (
    <div className="flex flex-col gap-4">
      <Card>
        <CardHeader className="flex-wrap">
          <div className="min-w-0">
            <Link href="/tournaments" className="text-muted-foreground text-xs hover:underline">
              ← All tournaments
            </Link>
            <h1 className="truncate text-lg font-semibold">{view.settings.name}</h1>
            <Settings view={view} />
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <span className={view.status === 'running' ? 'rounded bg-red-600 px-2 text-sm font-semibold text-white' : 'text-sm font-semibold'}>
              {view.status}
            </span>
            {actions.includes('edit') && (
              <Button variant="outline" onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/edit`)}>
                Edit
              </Button>
            )}
            {actions.includes('delete') && (
              <Button
                variant="outline"
                onClick={() =>
                  act(async () => {
                    await tournamentsApi.remove(id);
                    navigate('/tournaments');
                  }, `Delete ${view.settings.name}?`)
                }
              >
                Delete
              </Button>
            )}
            {actions.includes('start') && <Button onClick={() => act(() => tournamentsApi.start(id))}>Start</Button>}
            {actions.includes('cancel') && (
              <Button
                variant="outline"
                onClick={() => act(() => tournamentsApi.cancel(id), `Cancel ${view.settings.name}? Running games are stopped and not counted.`)}
              >
                Cancel
              </Button>
            )}
          </div>
        </CardHeader>
        {(failure || state.error) && (
          <CardContent className="text-sm text-red-700 dark:text-red-400">{failure ?? state.error}</CardContent>
        )}
        {view.status === 'registering' && view.entries.length < 2 && (
          <CardContent className="text-muted-foreground text-sm">The tournament can start with two entries.</CardContent>
        )}
      </Card>
      <div className="grid gap-4 lg:grid-cols-2">
        <Entries view={view} act={act} />
        {actions.includes('enter') && <Enter view={view} act={act} />}
      </div>
      <StandingsTable view={view} />
      <Rounds view={view} />
    </div>
  );
}
