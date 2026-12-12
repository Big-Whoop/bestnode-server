import { useEffect, useState } from 'react';
import { Link } from '@/components/Link';
import { FORMATS, TournamentDetail } from '@/components/TournamentDetail';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, usePolled, useTournamentStream } from '@/lib/api';
import { navigate } from '@/lib/router';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { currentRound, formatPoints, liveGameOf } from '@/lib/tournamentState';
import type { GameListEntry, Pairing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** Name; format and time control; MultiPV and Ponder. */
function Title({ view }: { view: TournamentView }) {
  const { settings } = view;
  return (
    <div className="min-w-0 text-sm">
      <Link href={`/tournaments/${encodeURIComponent(view.id)}`} className="block truncate font-semibold hover:underline" title={settings.name}>
        {settings.name}
      </Link>
      <p className="text-muted-foreground truncate text-xs">
        {FORMATS[settings.format]} · {formatTimeControl(settings.initialMs, settings.incrementMs)}
      </p>
      <p className="text-muted-foreground truncate text-xs">
        MultiPV {settings.multiPv} · Ponder {settings.ponder ? 'on' : 'off'}
      </p>
    </div>
  );
}

/** A game being played: its round label with a link to it, how long it runs, and both players with engine. */
function ActiveGame({
  game,
  entry,
  engines,
  current,
  now,
}: {
  game: Pairing;
  entry?: GameListEntry;
  engines: Record<string, string | null | undefined>;
  current: string;
  now: number;
}) {
  const started = entry ? Date.parse(entry.header.startedAt) : null;
  const side = (color: 'white' | 'black') => {
    const entrant = game[color] ?? '';
    const engine = entry?.header[color].idName ?? engines[entrant] ?? null;
    return (
      <div className="flex items-start gap-2">
        <span
          className={cn(
            'mt-1 inline-block h-3 w-3 shrink-0 rounded-full border border-border',
            color === 'white' ? 'bg-white' : 'bg-neutral-900',
          )}
        />
        <div className="min-w-0">
          <div className="truncate font-medium">{entrant}</div>
          {engine && <div className="text-muted-foreground truncate text-xs">{engine}</div>}
        </div>
      </div>
    );
  };
  return (
    <Card className={cn(game.gameId === current && 'ring-primary ring-1')}>
      <CardContent className="flex flex-col gap-2 text-sm">
        <div>
          <div className="flex items-center justify-between gap-2">
            <span className="tabular-nums">
              {game.round}.{game.board}.{game.game}
            </span>
            <Link
              href={`/games/${encodeURIComponent(game.gameId!)}`}
              className="rounded bg-red-600 px-1.5 text-xs font-semibold text-white uppercase hover:bg-red-700"
            >
              live
            </Link>
          </div>
          <div className="text-muted-foreground font-mono text-xs tabular-nums">{started != null ? formatDuration(now - started) : '–'}</div>
        </div>
        {side('white')}
        {side('black')}
      </CardContent>
    </Card>
  );
}

/** Place, name and points; an entry that is playing links to its game. */
function CompactStandings({ view, current }: { view: TournamentView; current: string }) {
  const { standings } = view.standings;
  if (standings.length === 0) {
    return <p className="text-muted-foreground px-3 py-2 text-sm">No standings yet.</p>;
  }
  return (
    <ol className="py-1 text-sm tabular-nums">
      {standings.map((standing) => {
        const game = liveGameOf(view.games, standing.entrant);
        return (
          <li key={standing.entrant}>
            <button
              type="button"
              disabled={!game}
              title={game ? `${standing.entrant}: to its game` : standing.entrant}
              onClick={() => game && navigate(`/games/${encodeURIComponent(game)}`)}
              className={cn(
                'flex w-full items-baseline gap-2 px-3 py-0.5 text-left enabled:hover:bg-muted',
                game === current && 'bg-primary/15 font-semibold',
                standing.withdrawn && 'text-muted-foreground line-through',
              )}
            >
              <span className="text-muted-foreground w-6 shrink-0 text-right">
                {standing.shared ? `${standing.place}=` : standing.place}
              </span>
              <span className="min-w-0 flex-1 truncate">{standing.entrant}</span>
              {game && <span className="h-1.5 w-1.5 shrink-0 self-center rounded-full bg-red-600" aria-label="playing" />}
              <span className="shrink-0 font-semibold">{formatPoints(standing.points)}</span>
            </button>
          </li>
        );
      })}
    </ol>
  );
}

/**
 * The game's tournament, live, in one column. Wide: the tournament's detail view. Compact: name, format, time
 * control, MultiPV and Ponder; the standings by place, name and points; the round being played with a button
 * for the detail view; and a box per game being played, with its running time and both players.
 */
export function LiveTournament({
  id,
  current,
  wide,
  onDetails,
}: {
  id: string;
  current: string;
  wide: boolean;
  onDetails: () => void;
}) {
  const state = useTournamentStream(id);
  const view = state.view;
  const { data: games } = usePolled(() => fetchGames('running'), wide ? null : 5_000, [wide]);
  const running = games ?? [];
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (wide) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [wide]);
  if (!view) {
    return (
      <Card>
        <CardContent className="text-muted-foreground text-sm">{state.error ?? 'Loading the tournament…'}</CardContent>
      </Card>
    );
  }
  if (wide) {
    return <TournamentDetail view={view} error={state.error} current={current} single />;
  }
  const round = currentRound(view.games);
  const active = view.games.filter((game) => game.status === 'playing' && game.gameId);
  const engines = Object.fromEntries(view.entries.map((entry) => [entry.id, entry.engineIdName]));
  return (
    <div className="flex flex-col gap-3">
      <Card>
        <CardContent>
          <Title view={view} />
        </CardContent>
      </Card>
      <Card>
        <CompactStandings view={view} current={current} />
      </Card>
      <Card>
        <CardContent className="flex items-center justify-between gap-2 text-sm">
          <span className="tabular-nums">{round ? `Round ${round.round}/${round.of}` : 'No rounds yet'}</span>
          <Button variant="outline" className="h-7 px-2" onClick={onDetails}>
            Details
          </Button>
        </CardContent>
      </Card>
      {active.map((game) => (
        <ActiveGame
          key={game.gameId}
          game={game}
          entry={running.find((candidate) => candidate.header.id === game.gameId)}
          engines={engines}
          current={current}
          now={now}
        />
      ))}
    </div>
  );
}
