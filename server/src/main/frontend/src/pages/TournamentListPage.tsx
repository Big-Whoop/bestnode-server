import { Fragment, type ReactNode } from 'react';
import { ListedFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { LiveBoards } from '@/components/LiveBoards';
import { PauseBadge } from '@/components/Pause';
import { useStoredFlag } from '@/components/SharedList';
import { TournamentCard, useAct } from '@/components/TournamentDetail';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { pauseApi, tournamentsApi, usePolled, useTournamentStream } from '@/lib/api';
import { settingsShortForm } from '@/lib/clock';
import { durationShort } from '@/lib/duration';
import { openingsText } from '@/lib/openings';
import { pauseLine } from '@/lib/pause';
import { scheduleText } from '@/lib/schedule';
import { partsOf } from '@/lib/names';
import { navigate } from '@/lib/router';
import { queueBadge } from '@/lib/queue';
import { startsColumn } from '@/lib/series';
import { useSession } from '@/lib/session';
import { useNow } from '@/lib/useNow';
import type { TournamentStatus, TournamentSummary } from '@/lib/types';


function TournamentRow({ tournament, now }: { tournament: TournamentSummary; now: number }) {
  const { settings } = tournament;
  const duration = durationShort(tournament, now);
  return (
    <Link
      href={`/tournaments/${encodeURIComponent(tournament.id)}`}
      className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5 px-3 py-2 hover:bg-muted sm:grid-cols-[1fr_auto_auto_auto]"
    >
      <span className="flex min-w-0 items-center gap-2">
        <span className="truncate font-medium">{settings.name}</span>
        {(tournament.queuePosition ?? 0) > 0 && (
          <span className="inline-flex h-6 shrink-0 items-center rounded-md bg-muted px-2 text-xs font-semibold text-muted-foreground" data-queued>
            {queueBadge(tournament.queuePosition)}
          </span>
        )}
        {tournament.start?.seriesId && (
          <span className="inline-flex h-6 shrink-0 items-center rounded-md bg-muted px-2 text-xs font-semibold text-muted-foreground" data-series>
            series
          </span>
        )}
        {tournament.pause && <PauseBadge pause={tournament.pause} />}
      </span>
      <span className="text-muted-foreground text-right tabular-nums">
        {settingsShortForm(settings)}
      </span>
      <span className="text-muted-foreground">
        {scheduleText(settings, tournament.challengerNames ?? (tournament.challengers ?? []).map((entrant) => partsOf(entrant).engine), tournament.entries - (tournament.challengers ?? []).length)}
        {settings.variant === 'chess960' ? ' · Chess960' : ''} · MultiPV {settings.multiPv}
        {settings.openings ? ` · ${openingsText(settings.openings)}` : ''}
        {settings.ponder ? ' · Ponder' : ''}
        {settings.visibility && settings.visibility !== 'public' ? ` · ${settings.visibility} only` : ''}
        {settings.openSlots > 0 ? ` · ${settings.openSlots} open` : ''}
        {tournament.status === 'registering' && settings.autoJoin && (settings.openSlots > 0 || settings.slots.some((slot) => slot.user))
          ? ' · auto-join'
          : ''}
        {tournament.owner ? ` · by ${tournament.owner}` : ''}
      </span>
      <span className="text-right tabular-nums">
        {tournament.status === 'registering' && tournament.start?.startsAt && (
          <span className="text-muted-foreground" data-starts>
            Starts {startsColumn(tournament.start.startsAt)} ·{' '}
          </span>
        )}
        {tournament.status === 'registering' && !tournament.start?.startsAt && tournament.start?.afterName && (
          <span className="text-muted-foreground" data-starts>
            Starts after {tournament.start.afterName} ·{' '}
          </span>
        )}
        {tournament.entries} entries
        {tournament.status !== 'registering' && ` · ${tournament.gamesPlayed}/${tournament.games} games`}
        {duration && (
          <>
            {' · '}
            <span className={tournament.status === 'running' ? 'text-info' : 'text-muted-foreground'} data-duration>
              {duration}
            </span>
          </>
        )}
      </span>
    </Link>
  );
}

function Section({
  title,
  tournaments,
  action,
  folded,
  onFold,
}: {
  title: string;
  tournaments: TournamentSummary[];
  action?: ReactNode;
  /** A section that folds: its rows hidden while folded, a button in its header shows them. */
  folded?: boolean;
  onFold?: (folded: boolean) => void;
}) {
  const now = useNow(30_000, tournaments.some((tournament) => tournament.status === 'running'));
  if (tournaments.length === 0) {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{title}</h2>
        <span className="flex items-center gap-3">
          <span className="text-muted-foreground text-sm">{tournaments.length}</span>
          {onFold && (
            <button type="button" className="text-muted-foreground text-sm hover:text-foreground" onClick={() => onFold(!folded)} aria-expanded={!folded} data-fold>
              {folded ? 'Show ▾' : 'Hide ▴'}
            </button>
          )}
          {action}
        </span>
      </CardHeader>
      {!folded && (
        <div className="divide-y divide-border text-sm">
          {tournaments.map((tournament) => (
            <TournamentRow key={tournament.id} tournament={tournament} now={now} />
          ))}
        </div>
      )}
    </Card>
  );
}

/** How many running tournaments the list shows with their card, as on their page (Peter 2026-12-16); the rest fold. */
const FEATURED_RUNNING = 3;

/** A running tournament's card, live, with the actions of its page; its row until the stream's first view. */
function RunningCard({ tournament }: { tournament: TournamentSummary }) {
  const state = useTournamentStream(tournament.id);
  const [act, failure] = useAct();
  const now = useNow(30_000, true);
  if (!state.view || state.deleted) {
    return (
      <Card className="text-sm">
        <TournamentRow tournament={tournament} now={now} />
      </Card>
    );
  }
  return (
    <div data-running-card>
      <TournamentCard view={state.view} error={state.error} act={act} failure={failure} listed follow={<ListedFollow view={state.view} />} />
    </div>
  );
}

const SECTIONS: [TournamentStatus, string][] = [
  ['running', 'Running'],
  ['registering', 'Open for entries'],
  ['finished', 'Finished'],
  ['cancelled', 'Cancelled'],
];

/**
 * The tournaments of a section: registering ones by their start time, those without one after them (F34); occurrences
 * of a series cancelled before their start only on the series page.
 */
function shown(tournaments: TournamentSummary[], status: TournamentStatus): TournamentSummary[] {
  const of = tournaments.filter((t) => t.status === status);
  if (status === 'cancelled') {
    return of.filter((t) => !(t.start?.seriesId && t.start.note));
  }
  if (status !== 'registering') {
    return of;
  }
  const at = (t: TournamentSummary) => (t.start?.startsAt ? Date.parse(t.start.startsAt) : Number.POSITIVE_INFINITY);
  return [...of].sort((a, b) => at(a) - at(b));
}

/**
 * Every tournament by status, the live boards below the running ones; refreshed every 10 s. The first running
 * tournaments show their card, live, the others fold in a list below them.
 */
export function TournamentListPage() {
  const { account } = useSession();
  const { data, error } = usePolled(tournamentsApi.list, 10_000, [account?.username]);
  const tournaments = data ?? [];
  const invitations = tournaments.filter((t) => t.invited && t.status === 'registering');
  const { data: site } = usePolled(pauseApi.site, 10_000, []);
  const [moreFolded, setMoreFolded] = useStoredFlag('bestnode.tournaments.more-running-folded', true);
  const running = shown(tournaments, 'running');
  const featured = running.slice(0, FEATURED_RUNNING);
  const sections: [string, string, TournamentSummary[]][] = [
    ['invitations', 'Invitations', invitations],
    ...SECTIONS.map(([status, title]): [string, string, TournamentSummary[]] =>
      status === 'running' ? [status, 'More running', running.slice(FEATURED_RUNNING)] : [status, title, shown(tournaments, status)],
    ),
  ];
  // the button sits in the header of the first list shown, so that it takes no row of its own
  const first = sections.find(([key, , of]) => of.length > 0 || (key === 'running' && featured.length > 0))?.[0];
  const empty = data !== undefined && data !== null && tournaments.length === 0;
  const newTournament = account && (
    <Button className="h-7 px-2.5" onClick={() => navigate('/tournaments/new')} data-new-tournament>
      New tournament
    </Button>
  );
  return (
    <div className="flex flex-col gap-4">
      {/* no title: the menu says which page this is */}
      {site?.pause && (
        <p className="rounded-md border border-warning/50 bg-warning/10 px-3 py-2 text-sm text-warning" data-site-pause>
          {pauseLine(site.pause)}
        </p>
      )}
      {error && <p className="rounded-md bg-danger/10 px-3 py-2 text-sm text-danger">{error}</p>}
      {!first && (empty || newTournament) && (
        <Card>
          <CardContent className="text-muted-foreground flex items-center justify-between gap-2 text-sm">
            <span>{empty && 'No tournament yet.'}</span>
            {newTournament}
          </CardContent>
        </Card>
      )}
      {sections.map(([key, title, of]) => (
        <Fragment key={key}>
          {key === 'running' && featured.length > 0 && (
            <>
              <div className="flex items-center justify-between gap-3 px-3" data-running-heading>
                <h2 className="font-semibold">Running</h2>
                <span className="flex items-center gap-3">
                  <span className="text-muted-foreground text-sm">{running.length}</span>
                  {key === first ? newTournament : undefined}
                </span>
              </div>
              {featured.map((tournament) => (
                <RunningCard key={tournament.id} tournament={tournament} />
              ))}
            </>
          )}
          <Section
            title={title}
            tournaments={of}
            action={key === first && key !== 'running' ? newTournament : undefined}
            {...(key === 'running' ? { folded: moreFolded, onFold: setMoreFolded } : {})}
          />
          {key === 'running' && <LiveBoards kind="tournaments" />}
        </Fragment>
      ))}
    </div>
  );
}
