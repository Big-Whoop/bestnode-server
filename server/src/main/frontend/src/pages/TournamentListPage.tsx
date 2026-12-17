import { t } from '@/lib/i18n';
import { Fragment, type ReactNode, useEffect, useState } from 'react';
import { ListedFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { LiveBoards } from '@/components/LiveBoards';
import { Pager, usePage } from '@/components/Pager';
import { PauseBadge } from '@/components/Pause';
import { useStoredFlag } from '@/components/SharedList';
import { Settings } from '@/components/TournamentDetail';
import { TournamentBanner } from '@/components/TournamentStory';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { pauseApi, tournamentsApi, usePolled, useTournamentStream } from '@/lib/api';
import { settingsShortForm } from '@/lib/clock';
import { durationShort } from '@/lib/duration';
import { openingsText } from '@/lib/openings';
import { PAGE_SIZE, pageOf, pageWithin } from '@/lib/paging';
import { pauseLine } from '@/lib/pause';
import { scheduleText } from '@/lib/schedule';
import { partsOf } from '@/lib/names';
import { navigate } from '@/lib/router';
import { queueBadge } from '@/lib/queue';
import { startsColumn } from '@/lib/series';
import { useSession } from '@/lib/session';
import { useNow } from '@/lib/useNow';
import type { TournamentPage, TournamentSummary } from '@/lib/types';
import { cn } from '@/lib/utils';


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
            {t('list.series')}
          </span>
        )}
        {tournament.pause && <PauseBadge pause={tournament.pause} />}
      </span>
      <span className="text-muted-foreground text-right tabular-nums">
        {settingsShortForm(settings)}
      </span>
      <span className="text-muted-foreground">
        {scheduleText(settings, tournament.challengerNames ?? (tournament.challengers ?? []).map((entrant) => partsOf(entrant).engine), tournament.entries - (tournament.challengers ?? []).length)}
        {settings.variant === 'chess960' ? ` · ${t('common.chess960')}` : ''} · {t('list.multiPv', { count: settings.multiPv })}
        {settings.openings ? ` · ${openingsText(settings.openings)}` : ''}
        {settings.ponder ? ` · ${t('list.ponder')}` : ''}
        {settings.visibility && settings.visibility !== 'public' ? ` · ${t(`list.visibility.${settings.visibility}`)}` : ''}
        {settings.openSlots > 0 ? ` · ${t('list.open', { count: settings.openSlots })}` : ''}
        {tournament.status === 'registering' && settings.autoJoin && (settings.openSlots > 0 || settings.slots.some((slot) => slot.user))
          ? ` · ${t('list.autoJoin')}`
          : ''}
        {tournament.owner ? ` · ${t('list.by', { owner: tournament.owner })}` : ''}
      </span>
      <span className="text-right tabular-nums">
        {tournament.status === 'registering' && tournament.start?.startsAt && (
          <span className="text-muted-foreground" data-starts>
            {t('list.starts', { when: startsColumn(tournament.start.startsAt) })} ·{' '}
          </span>
        )}
        {tournament.status === 'registering' && !tournament.start?.startsAt && tournament.start?.afterName && (
          <span className="text-muted-foreground" data-starts>
            {t('list.startsAfter', { name: tournament.start.afterName })} ·{' '}
          </span>
        )}
        {t('list.entries', { count: tournament.entries })}
        {tournament.status !== 'registering' && ` · ${t('list.games', { done: tournament.gamesPlayed, all: tournament.games })}`}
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
  total = tournaments.length,
  pager,
  action,
  status,
}: {
  title: string;
  tournaments: TournamentSummary[];
  /** How many the list has on all its pages. */
  total?: number;
  pager?: ReactNode;
  action?: ReactNode;
  status: string;
}) {
  const now = useNow(30_000, tournaments.some((tournament) => tournament.status === 'running'));
  if (total === 0) {
    return null;
  }
  return (
    <Card data-tournaments={status}>
      <CardHeader>
        <h2 className="font-semibold">{title}</h2>
        <span className="flex items-center gap-3">
          <span className="text-muted-foreground text-sm">{total}</span>
          {action}
        </span>
      </CardHeader>
      <div className="divide-y divide-border text-sm">
        {tournaments.map((tournament) => (
          <TournamentRow key={tournament.id} tournament={tournament} now={now} />
        ))}
      </div>
      {pager}
    </Card>
  );
}

/** Folds a box: big enough to be seen (Peter 2026-12-16). */
function FoldButton({ folded, onFold }: { folded: boolean; onFold: (folded: boolean) => void }) {
  return (
    <Button variant="outline" className="h-7 px-2.5 text-sm" onClick={() => onFold(!folded)} aria-expanded={!folded} data-fold>
      {folded ? 'Show ▾' : 'Hide ▴'}
    </Button>
  );
}

/** How many running tournaments the list shows before the line that shows the rest (Peter 2026-12-16). */
const FEATURED_RUNNING = 3;

/**
 * A running tournament's banner as on its page, live, with only the follow dropdown beside its badge (Peter
 * 2026-12-16); its row until the stream's first view.
 */
function RunningBanner({ tournament, now }: { tournament: TournamentSummary; now: number }) {
  const state = useTournamentStream(tournament.id);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const view = state.view;
  if (!view || state.deleted) {
    return (
      <div className="text-sm">
        <TournamentRow tournament={tournament} now={now} />
      </div>
    );
  }
  const badges = (
    <>
      <span
        className={cn(
          'inline-flex h-6 shrink-0 items-center rounded-md px-2 text-xs font-semibold',
          view.status === 'running' ? 'bg-info-strong text-info-foreground' : 'bg-muted text-muted-foreground',
        )}
        data-status
      >
        {view.status}
      </span>
      {view.pause && <PauseBadge pause={view.pause} />}
      <span className="flex items-center gap-2 text-sm">
        <ListedFollow view={view} />
      </span>
    </>
  );
  return (
    <div className="px-3 py-3" data-running-banner>
      <TournamentBanner view={view} badges={badges} settings={<Settings view={view} />} settingsOpen={settingsOpen} onSettings={setSettingsOpen} listed />
    </div>
  );
}

/**
 * The running tournaments in one box that folds: the first ones with their banner, the others, also with their banner
 * (Peter 2026-12-17), behind a line that shows them, lines between them all (Peter 2026-12-16).
 */
function RunningSection({ running, action }: { running: TournamentSummary[]; action?: ReactNode }) {
  const [folded, setFolded] = useStoredFlag('bestnode.tournaments.running-folded', false);
  const [moreShown, setMoreShown] = useStoredFlag('bestnode.tournaments.more-running-shown', false);
  const now = useNow(30_000, running.length > 0);
  if (running.length === 0) {
    return null;
  }
  const rest = running.slice(FEATURED_RUNNING);
  return (
    <Card data-running>
      <CardHeader>
        <h2 className="font-semibold">{t('list.running')}</h2>
        <span className="flex items-center gap-3">
          <span className="text-muted-foreground text-sm">{running.length}</span>
          <FoldButton folded={folded} onFold={setFolded} />
          {action}
        </span>
      </CardHeader>
      {!folded && (
        <div className="divide-y divide-border">
          {running.slice(0, FEATURED_RUNNING).map((tournament) => (
            <RunningBanner key={tournament.id} tournament={tournament} now={now} />
          ))}
          {rest.length > 0 && (
            <button
              type="button"
              className="text-muted-foreground w-full px-3 py-2 text-left text-sm hover:bg-muted hover:text-foreground"
              onClick={() => setMoreShown(!moreShown)}
              aria-expanded={moreShown}
              data-more-running
            >
              {moreShown ? t('list.hideOthers', { count: rest.length }) : t('list.moreRunning', { count: rest.length })}
            </button>
          )}
          {moreShown && rest.length > 0 && (
            <div className="divide-y divide-border">
              {rest.map((tournament) => (
                <RunningBanner key={tournament.id} tournament={tournament} now={now} />
              ))}
            </div>
          )}
        </div>
      )}
    </Card>
  );
}

/** Those open for entries by their start time, those without one after them (F34). */
function byStart(tournaments: TournamentSummary[]): TournamentSummary[] {
  const at = (t: TournamentSummary) => (t.start?.startsAt ? Date.parse(t.start.startsAt) : Number.POSITIVE_INFINITY);
  return [...tournaments].sort((a, b) => at(a) - at(b));
}

/** One page of a list the browser holds whole: the invitations and those open for entries. */
function useLocalPage(name: string, tournaments: TournamentSummary[]): [TournamentSummary[], ReactNode] {
  const [page, setPage] = usePage(name);
  return [pageOf(tournaments, page, PAGE_SIZE), <Pager page={page} total={tournaments.length} pageSize={PAGE_SIZE} onPage={setPage} />];
}

/**
 * One page of the finished or cancelled tournaments from the server, which may be many; occurrences of a series
 * cancelled before their start only on the series page.
 */
function useServerPage(status: 'finished' | 'cancelled', account: string | undefined): {
  page: TournamentPage | null;
  pager: ReactNode;
  error: string | null;
} {
  const [page, setPage] = usePage(status);
  const { data, error } = usePolled(() => tournamentsApi.page(status, page, PAGE_SIZE), 10_000, [status, page, account]);
  const total = data?.total ?? 0;
  useEffect(() => {
    // a list that shrank below the page shown goes to its last page
    if (data && page > 0 && pageWithin(page, total, PAGE_SIZE) !== page) {
      setPage(pageWithin(page, total, PAGE_SIZE));
    }
  }, [data, page, total, setPage]);
  return { page: data, pager: <Pager page={page} total={total} pageSize={PAGE_SIZE} onPage={setPage} />, error };
}

/**
 * Every tournament by status, the live boards below the running ones; refreshed every 10 s. The first running
 * tournaments show their card, live, the others fold in a list below them. Invitations and those open for entries,
 * finished and cancelled ones are each in pages of 20.
 */
export function TournamentListPage() {
  const { account } = useSession();
  const username = account?.username;
  const running = usePolled(() => tournamentsApi.listOf('running'), 10_000, [username]);
  const registering = usePolled(() => tournamentsApi.listOf('registering'), 10_000, [username]);
  const finished = useServerPage('finished', username);
  const cancelled = useServerPage('cancelled', username);
  const open = byStart(registering.data ?? []);
  const [invitationsShown, invitationsPager] = useLocalPage('invitations', open.filter((t) => t.invited));
  const [openShown, openPager] = useLocalPage('open', open);
  const { data: site } = usePolled(pauseApi.site, 10_000, []);
  const sections: { key: string; title: string; shown: TournamentSummary[]; total: number; pager?: ReactNode }[] = [
    { key: 'invitations', title: t('list.invitations'), shown: invitationsShown, total: open.filter((t) => t.invited).length, pager: invitationsPager },
    { key: 'running', title: t('list.running'), shown: running.data ?? [], total: (running.data ?? []).length },
    { key: 'registering', title: t('list.openForEntries'), shown: openShown, total: open.length, pager: openPager },
    { key: 'finished', title: t('list.finished'), shown: finished.page?.tournaments ?? [], total: finished.page?.total ?? 0, pager: finished.pager },
    { key: 'cancelled', title: t('list.cancelled'), shown: cancelled.page?.tournaments ?? [], total: cancelled.page?.total ?? 0, pager: cancelled.pager },
  ];
  const error = running.error ?? registering.error ?? finished.error ?? cancelled.error;
  // the button sits in the header of the first list shown, so that it takes no row of its own
  const first = sections.find((section) => section.total > 0)?.key;
  const loaded = running.data != null && registering.data != null && finished.page != null && cancelled.page != null;
  const empty = loaded && !first;
  const newTournament = account && (
    <Button className="h-7 px-2.5" onClick={() => navigate('/tournaments/new')} data-new-tournament>
      {t('list.new')}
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
            <span>{empty && t('list.none')}</span>
            {newTournament}
          </CardContent>
        </Card>
      )}
      {sections.map(({ key, title, shown, total, pager }) => (
        <Fragment key={key}>
          {key === 'running' ? (
            <RunningSection running={shown} action={key === first ? newTournament : undefined} />
          ) : (
            <Section title={title} status={key} tournaments={shown} total={total} pager={pager} action={key === first ? newTournament : undefined} />
          )}
          {key === 'running' && <LiveBoards kind="tournaments" />}
        </Fragment>
      ))}
    </div>
  );
}
