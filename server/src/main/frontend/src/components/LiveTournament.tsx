import { Link } from '@/components/Link';
import { Rounds, StandingsTable } from '@/components/TournamentParts';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { useTournamentStream } from '@/lib/api';
import { navigate } from '@/lib/router';
import { currentRound, formatPoints, liveGameOf } from '@/lib/tournamentState';
import type { TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

function Title({ view }: { view: TournamentView }) {
  const round = currentRound(view.games);
  return (
    <div className="min-w-0">
      <Link href={`/tournaments/${encodeURIComponent(view.id)}`} className="block truncate font-semibold hover:underline">
        {view.settings.name}
      </Link>
      {round && (
        <p className="text-muted-foreground text-xs">
          Round {round.round} of {round.of}
          {view.status !== 'running' && ` · ${view.status}`}
        </p>
      )}
    </div>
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
        const game = liveGameOf(view.games, standing.client);
        return (
          <li key={standing.client}>
            <button
              type="button"
              disabled={!game}
              title={game ? `${standing.client}: to its game` : standing.client}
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
              <span className="min-w-0 flex-1 truncate">{standing.client}</span>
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
 * The game's tournament, live. Compact: name, round being played and the standings by place, name and points.
 * Wide: the full standings with crosstable and every round's games, each a link to switch games.
 */
export function LiveTournament({ id, current, wide }: { id: string; current: string; wide: boolean }) {
  const state = useTournamentStream(id);
  const view = state.view;
  if (!view) {
    return (
      <Card>
        <CardContent className="text-muted-foreground text-sm">{state.error ?? 'Loading the tournament…'}</CardContent>
      </Card>
    );
  }
  if (!wide) {
    return (
      <Card>
        <CardHeader>
          <Title view={view} />
        </CardHeader>
        <CompactStandings view={view} current={current} />
      </Card>
    );
  }
  return (
    <div className="flex flex-col gap-3">
      <Card>
        <CardHeader className="border-b-0">
          <Title view={view} />
        </CardHeader>
      </Card>
      <StandingsTable view={view} />
      <Rounds view={view} current={current} />
    </div>
  );
}
