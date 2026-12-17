import { t } from '@/lib/i18n';
import { useEffect, useState } from 'react';
import { FollowDialogs, FollowSelect, useFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { RoundProgress } from '@/components/RoundProgress';
import { SharedList, SharedLists, useStoredFlag } from '@/components/SharedList';
import { TournamentDetail } from '@/components/TournamentDetail';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, usePolled, useTournamentStream } from '@/lib/api';
import { formatDuration, settingsShortForm } from '@/lib/clock';
import { durationStart } from '@/lib/gameState';
import { displayNames, ownerLine, partsOf } from '@/lib/names';
import { gauntletText } from '@/lib/schedule';
import { formatPoints, liveGameOf } from '@/lib/tournamentState';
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
        {gauntletText(view)}
        {settings.variant === 'chess960' ? ' · Chess960' : ''} · {settingsShortForm(settings)}
      </p>
      <p className="text-muted-foreground truncate text-xs">
        {t('live.multiPv', { count: settings.multiPv, ponder: settings.ponder ? t('common.on') : t('common.off') })}
      </p>
    </div>
  );
}

/** A game being played: its round label with a link to it, how long it runs, and both players with engine. */
function ActiveGame({
  game,
  entry,
  engines,
  name,
  current,
  now,
}: {
  game: Pairing;
  entry?: GameListEntry;
  engines: Record<string, string | null | undefined>;
  name: (entrant: string) => string;
  current: string;
  now: number;
}) {
  const started = entry ? durationStart(entry.header, entry.status) : NaN;
  const side = (color: 'white' | 'black') => {
    const entrant = game[color] ?? '';
    const uci = entry?.header[color].idName ?? engines[entrant] ?? null;
    return (
      <div className="flex items-start gap-2">
        <span
          className={cn(
            'mt-1 inline-block h-3 w-3 shrink-0 rounded-full border border-border',
            color === 'white' ? 'bg-[var(--bar-white-background)]' : 'bg-[var(--bar-black-background)]',
          )}
        />
        <div className="min-w-0" title={uci ? `UCI: ${uci}` : undefined}>
          <div className="truncate font-medium">{name(entrant)}</div>
          <div className="text-muted-foreground truncate text-xs">{ownerLine(partsOf(entrant).client)}</div>
        </div>
      </div>
    );
  };
  return (
    <Card className={cn('shadow-none', game.gameId === current && 'ring-primary ring-1')}>
      <CardContent className="flex flex-col gap-2 text-sm">
        <div>
          <div className="flex items-center justify-between gap-2">
            <span className="tabular-nums">
              {game.round}.{game.board}.{game.game}
            </span>
            <Link
              href={`/games/${encodeURIComponent(game.gameId!)}`}
              className="rounded bg-info-strong px-1.5 text-xs font-semibold text-info-foreground uppercase hover:bg-info-strong/85"
            >
              {t('rounds.live')}
            </Link>
          </div>
          <div className="text-muted-foreground font-mono text-xs tabular-nums">{Number.isNaN(started) ? '–' : formatDuration(Math.max(0, now - started))}</div>
        </div>
        {side('white')}
        {side('black')}
      </CardContent>
    </Card>
  );
}

/** Place, name and points; the players of the game on screen are marked. Switching games is the rounds' job. */
function CompactStandings({ view, current }: { view: TournamentView; current: string }) {
  const { standings } = view.standings;
  const name = displayNames(view.entries);
  if (standings.length === 0) {
    return <p className="text-muted-foreground px-3 py-2 text-sm">{t('live.noStandings')}</p>;
  }
  return (
    <ol className="py-1 text-sm tabular-nums">
      {standings.map((standing) => (
        <li
          key={standing.entrant}
          title={standing.entrant}
          className={cn(
            'flex items-baseline gap-2 px-3 py-0.5',
            liveGameOf(view.games, standing.entrant) === current && 'bg-primary/15 font-semibold',
            standing.withdrawn && 'text-muted-foreground line-through',
          )}
        >
          <span className="text-muted-foreground w-6 shrink-0 text-right">{standing.shared ? `${standing.place}=` : standing.place}</span>
          <span className="min-w-0 flex-1 truncate">{name(standing.entrant)}</span>
          <span className="shrink-0 font-semibold">{formatPoints(standing.points)}</span>
        </li>
      ))}
    </ol>
  );
}

/**
 * The game's tournament, live, in one column, with the follow dropdown that switches to another game of it
 * once the game on screen has ended. Wide: the tournament's detail view. Compact: name, format, time
 * control, MultiPV and Ponder, and the follow dropdown; the progress by round (F11) with a button for the detail view;
 * then, sharing the column's height and each foldable (Peter, 2026-12-14), the standings by place, name and points
 * on top and a box per game being played, with its running time and both players (the way to another game).
 */
export function LiveTournament({
  id,
  current,
  wide,
  onDetails,
  onView,
}: {
  id: string;
  current: string;
  wide: boolean;
  onDetails: () => void;
  /** Told the tournament whenever it changes, for the game page's player bars (F23). */
  onView?: (view: TournamentView | null) => void;
}) {
  const state = useTournamentStream(id);
  const [standingsOpen, setStandingsOpen] = useStoredFlag('bestnode.tournamentColumn.compactStandings', true);
  const [gamesOpen, setGamesOpen] = useStoredFlag('bestnode.tournamentColumn.compactGames', true);
  const view = state.view;
  useEffect(() => {
    onView?.(view ?? null);
  }, [view, onView]);
  const follow = useFollow(id, view, current);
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
        <CardContent className="text-muted-foreground text-sm">{state.error ?? t('live.loading')}</CardContent>
      </Card>
    );
  }
  const followSelect = (
    <>
      <FollowSelect view={view} current={current} follow={follow.follow} onChange={follow.choose} />
      <FollowDialogs control={follow} view={view} />
    </>
  );
  if (wide) {
    return <TournamentDetail view={view} error={state.error} current={current} single follow={followSelect} />;
  }
  const active = view.games.filter((game) => game.status === 'playing' && game.gameId);
  const engines = Object.fromEntries(view.entries.map((entry) => [entry.id, entry.engineIdName]));
  const name = displayNames(view.entries);
  return (
    <div className="shared-host flex flex-col gap-3">
      <Card>
        <CardContent className="flex flex-col gap-2">
          <Title view={view} />
          {followSelect}
        </CardContent>
      </Card>
      <Card>
        <CardContent className="text-sm">
          {view.games.length === 0 ? (
            <div className="flex items-center justify-between gap-2">
              <span>{t('live.noRounds')}</span>
              <Button variant="outline" className="h-7 px-2" onClick={onDetails}>
                {t('live.details')}
              </Button>
            </div>
          ) : (
            <RoundProgress
              view={view}
              action={
                <Button variant="outline" className="h-7 px-2" onClick={onDetails}>
                  {t('live.details')}
                </Button>
              }
            />
          )}
        </CardContent>
      </Card>
      <SharedLists>
        <SharedList
          title={<h2 className="font-semibold">{t('live.standings')}</h2>}
          name={t('live.standingsName')}
          open={standingsOpen}
          onOpen={setStandingsOpen}
          scrollKey={`${view.id}.compact.standings`}
        >
          <CompactStandings view={view} current={current} />
        </SharedList>
        <SharedList
          title={<h2 className="font-semibold">{t('live.runningGames')}</h2>}
          name={t('live.runningGamesName')}
          controls={<span className="text-muted-foreground text-xs tabular-nums">{active.length}</span>}
          open={gamesOpen}
          onOpen={setGamesOpen}
          scrollKey={`${view.id}.compact.games`}
        >
          {active.length === 0 ? (
            <p className="text-muted-foreground px-3 py-2 text-sm">{t('rounds.noneNow')}</p>
          ) : (
            <div className="flex flex-col gap-2 p-2">
              {active.map((game) => (
                <ActiveGame
                  key={game.gameId}
                  game={game}
                  entry={running.find((candidate) => candidate.header.id === game.gameId)}
                  engines={engines}
                  name={name}
                  current={current}
                  now={now}
                />
              ))}
            </div>
          )}
        </SharedList>
      </SharedLists>
    </div>
  );
}
