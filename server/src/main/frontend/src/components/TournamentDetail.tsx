import { type ReactNode, useState } from 'react';
import { Link } from '@/components/Link';
import { RoundProgress } from '@/components/RoundProgress';
import { Rounds } from '@/components/TournamentParts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, usePolled } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { navigate } from '@/lib/router';
import { detailOf, partsOf, shortNames } from '@/lib/names';
import { allowedActions, formatPoints, limitsText, whyNotEnter } from '@/lib/tournamentState';
import type { EntryView, Standing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

export const FORMATS = { 'round-robin': 'Round robin', 'double-round-robin': 'Double round robin' } as const;

/** Settings stored before F11 have no round mode: they play with available opponents. */
export const ROUND_MODES = { 'round-by-round': 'Round by round', 'available-opponents': 'Available opponents' } as const;

function since(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}

export function Settings({ view }: { view: TournamentView }) {
  const { settings } = view;
  const items = [
    FORMATS[settings.format],
    ROUND_MODES[settings.roundMode ?? 'available-opponents'],
    formatTimeControl(settings.initialMs, settings.incrementMs),
    `MultiPV ${settings.multiPv}`,
    settings.ponder ? 'Ponder on' : 'Ponder off',
    settings.access === 'closed' ? `Closed (${settings.allowedClients.join(', ') || 'nobody'})` : 'Open',
    settings.maxEntrants ? `at most ${settings.maxEntrants} entries` : null,
    settings.startFens.length > 0 ? `${settings.startFens.length} start positions` : null,
  ].filter(Boolean);
  return <p className="text-muted-foreground text-xs">{items.join(' · ')}</p>;
}


/** Entries in standings order once there are standings, in entry order before; `entrant` is `<client>/<engine>`. */
export function entryRows(view: TournamentView): { entry: EntryView | null; standing: Standing | null; entrant: string }[] {
  type Row = { entry: EntryView | null; standing: Standing | null; entrant: string };
  const { standings } = view.standings;
  if (standings.length === 0) {
    return view.entries.map((entry) => ({ entry, standing: null, entrant: entry.id }));
  }
  const rows: Row[] = standings.map((standing) => ({
    entry: view.entries.find((entry) => entry.id === standing.entrant) ?? null,
    standing,
    entrant: standing.entrant,
  }));
  for (const entry of view.entries) {
    if (!standings.some((standing) => standing.entrant === entry.id)) {
      rows.push({ entry, standing: null, entrant: entry.id });
    }
  }
  return rows;
}

/**
 * Entries and standings in one list: place, the entry with connection, engine and absence or withdrawal,
 * points, Sonneborn-Berger, wins, games and (where the list is wide enough) the crosstable, and the entry's actions.
 */
function EntryStandings({
  view,
  act,
  current,
  liveLinks,
}: {
  view: TournamentView;
  act: (run: () => Promise<unknown>, confirm?: string) => void;
  current?: string;
  liveLinks: boolean;
}) {
  const actions = allowedActions(view.status, view.entries.length);
  const { crosstable } = view.standings;
  const rows = entryRows(view);
  const scored = view.standings.standings.length > 0;
  const name = shortNames(rows.map((row) => row.entrant));
  return (
    <Card className="@container">
      <CardHeader>
        <h2 className="font-semibold">{scored ? 'Standings' : 'Entries'}</h2>
        <span className="text-muted-foreground text-sm">{view.entries.filter((entry) => entry.status === 'active').length} entries</span>
      </CardHeader>
      {rows.length === 0 && <CardContent className="text-muted-foreground text-sm">No entry yet.</CardContent>}
      {rows.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full text-sm tabular-nums">
            {scored && (
              <thead className="text-muted-foreground text-xs whitespace-nowrap">
                <tr className="border-b border-border">
                  <th className="px-3 py-1 text-left">#</th>
                  <th className="px-2 py-1 text-left">Entry</th>
                  <th className="px-2 py-1 text-right">Pts</th>
                  <th className="hidden px-2 py-1 text-right @xl:table-cell" title="Sonneborn-Berger">
                    SB
                  </th>
                  <th className="px-2 py-1 text-right">Wins</th>
                  <th className="px-2 py-1 text-right">Games</th>
                  {crosstable.map((row, index) => (
                    <th key={row.entrant} className="hidden px-2 py-1 text-center @3xl:table-cell" title={row.entrant}>
                      {index + 1}
                    </th>
                  ))}
                  <th className="hidden @xl:table-cell" />
                </tr>
              </thead>
            )}
            <tbody>
              {rows.map(({ entry, standing, entrant }) => {
                const cross = crosstable.find((candidate) => candidate.entrant === entrant);
                const playing = view.games.find(
                  (game) => game.status === 'playing' && game.gameId && (game.white === entrant || game.black === entrant),
                );
                const buttons = (
                  <>
                    {entry && actions.includes('remove') && (
                      <Button variant="ghost" onClick={() => act(() => tournamentsApi.leave(view.id, entry))}>
                        Remove
                      </Button>
                    )}
                    {entry && actions.includes('withdraw') && entry.status === 'active' && (
                      <Button
                        variant="ghost"
                        onClick={() =>
                          act(() => tournamentsApi.leave(view.id, entry), `Withdraw ${entry.id}? Its remaining games are lost.`)
                        }
                      >
                        Withdraw
                      </Button>
                    )}
                  </>
                );
                return (
                  <tr key={entrant} className={cn('border-b border-border last:border-0', playing && playing.gameId === current && 'bg-primary/10')}>
                    <td className="px-3 py-1.5 align-top whitespace-nowrap">
                      {standing ? (standing.shared ? `${standing.place}=` : standing.place) : entry?.number ?? ''}
                    </td>
                    <td className="min-w-32 px-2 py-1.5">
                      <div className="flex items-center gap-2">
                        <span
                          className={`h-2 w-2 shrink-0 rounded-full ${entry?.connected ? 'bg-green-600' : 'bg-zinc-400'}`}
                          title={entry?.connected ? 'connected' : 'not connected'}
                        />
                        <span className={cn('font-medium', standing?.withdrawn && 'text-muted-foreground line-through')} title={entrant}>
                          {name(entrant)}
                        </span>
                        {playing && liveLinks && (
                          <Link
                            href={`/games/${encodeURIComponent(playing.gameId!)}`}
                            className="rounded bg-blue-600 px-1.5 text-[10px] font-semibold text-white uppercase"
                          >
                            live
                          </Link>
                        )}
                      </div>
                      <div className="text-muted-foreground text-xs">
                        {detailOf(entry?.engineIdName, entry?.client ?? partsOf(entrant).client)}
                        {entry?.absentSince && <span className="ml-2 text-amber-700 dark:text-amber-400">away since {since(entry.absentSince)}</span>}
                        {entry?.status === 'withdrawn' && (
                          <span className="ml-2 text-red-700 dark:text-red-400">withdrawn: {entry.withdrawnReason}</span>
                        )}
                      </div>
                      <div className="-ml-3 @xl:hidden [&_button]:h-7 [&_button]:text-xs">{buttons}</div>
                    </td>
                    {scored && (
                      <>
                        <td className="px-2 py-1.5 text-right align-top font-semibold">{standing ? formatPoints(standing.points) : ''}</td>
                        <td className="hidden px-2 py-1.5 text-right align-top @xl:table-cell">{standing?.sonnebornBerger.toFixed(2) ?? ''}</td>
                        <td className="px-2 py-1.5 text-right align-top">{standing?.wins ?? ''}</td>
                        <td className="px-2 py-1.5 text-right align-top">{standing?.played ?? ''}</td>
                        {crosstable.map((opponent) => (
                          <td key={opponent.entrant} className="hidden px-2 py-1.5 text-center align-top whitespace-nowrap @3xl:table-cell">
                            {opponent.entrant === entrant ? (
                              <span className="text-muted-foreground">×</span>
                            ) : (
                              (cross?.results[opponent.entrant] ?? []).join(' ')
                            )}
                          </td>
                        ))}
                      </>
                    )}
                    <td className="hidden px-2 py-1 text-right align-top @xl:table-cell">{buttons}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </Card>
  );
}

function Enter({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>) => void }) {
  const { data: clients } = usePolled(tournamentsApi.clients, 5_000, [view.id]);
  const candidates = (clients ?? [])
    .map((client) => ({
      client,
      engines: client.engines.filter((engine) => !view.entries.some((entry) => entry.id === `${client.name}/${engine.name}`)),
    }))
    .filter(({ client, engines }) => engines.length > 0 || client.engines.length === 0);
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">Enter an engine</h2>
      </CardHeader>
      {candidates.length === 0 && (
        <CardContent className="text-muted-foreground text-sm">No other engine is known. Start a client to enter its engines.</CardContent>
      )}
      <div className="divide-y divide-border text-sm">
        {candidates.map(({ client, engines }) => (
          <div key={client.name} className="px-3 py-2">
            <div className="flex flex-wrap items-baseline gap-x-3">
              <span className="font-medium">{client.name}</span>
              <span className="text-muted-foreground text-xs">
                {!client.connected ? 'not connected' : client.engines.length === 0 ? 'has not reported its engines yet' : limitsText(client.limits)}
              </span>
            </div>
            {engines.map((engine) => {
              const reason = whyNotEnter(client, engine, view);
              return (
                <div key={engine.name} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-1 pl-4">
                  <span>{engine.name}</span>
                  <span className="text-muted-foreground">{engine.idName ?? ''}</span>
                  <span className="flex-1" />
                  {reason ? (
                    <span className="text-muted-foreground text-xs">{reason}</span>
                  ) : (
                    <Button variant="outline" onClick={() => act(() => tournamentsApi.enter(view.id, client.name, engine.name))}>
                      Enter
                    </Button>
                  )}
                </div>
              );
            })}
          </div>
        ))}
      </div>
    </Card>
  );
}

/**
 * A tournament's detail view: name, settings, status and actions; entries and standings in one list; entering
 * a client while it registers; the rounds. The tournament page shows it, and the game page in its wide
 * tournament column (`single`: one column, rounds first and the only way to another game, `current` marks the
 * game on screen, `follow` the follow dropdown).
 */
export function TournamentDetail({
  view,
  error,
  current,
  single = false,
  follow,
}: {
  view: TournamentView;
  error?: string | null;
  current?: string;
  single?: boolean;
  /** The game page's follow dropdown, shown under the progress. */
  follow?: ReactNode;
}) {
  const [failure, setFailure] = useState<string | null>(null);
  const id = view.id;
  const act = (run: () => Promise<unknown>, confirmation?: string) => {
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    setFailure(null);
    run().catch((problem: Error) => setFailure(problem.message));
  };
  const actions = allowedActions(view.status, view.entries.length);
  return (
    <div className={cn('flex flex-col', single ? 'gap-3' : 'gap-4')}>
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
            <span className={view.status === 'running' ? 'rounded bg-blue-600 px-2 text-sm font-semibold text-white' : 'text-sm font-semibold'}>
              {view.status}
            </span>
            {actions.includes('edit') && (
              <Button variant="outline" onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/edit`)}>
                Edit
              </Button>
            )}
            <Button variant="outline" title="A new tournament with these settings; entries are made anew" onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/clone`)}>
              Clone
            </Button>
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
        {view.status !== 'registering' && view.games.length > 0 && (
          <CardContent className="max-w-md">
            <RoundProgress view={view} />
          </CardContent>
        )}
        {follow && <CardContent className="max-w-md">{follow}</CardContent>}
        {(failure || error) && (
          <CardContent className="text-sm text-red-700 dark:text-red-400">{failure ?? error}</CardContent>
        )}
        {view.status === 'registering' && view.entries.length < 2 && (
          <CardContent className="text-muted-foreground text-sm">The tournament can start with two entries.</CardContent>
        )}
      </Card>
      {single && <Rounds view={view} current={current} single />}
      <EntryStandings view={view} act={act} current={current} liveLinks={!single} />
      {actions.includes('enter') && <Enter view={view} act={act} />}
      {!single && <Rounds view={view} current={current} />}
    </div>
  );
}
