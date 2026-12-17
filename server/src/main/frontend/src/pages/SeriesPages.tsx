import { locale, t } from '@/lib/i18n';
import { type ReactNode, useState } from 'react';
import { Chip } from '@/components/FeaturedTournament';
import { Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { PlaceNumber } from '@/components/TournamentStory';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { seriesApi, usePolled } from '@/lib/api';
import { durationShort } from '@/lib/duration';
import { navigate } from '@/lib/router';
import { browserZone, countdown, localClock, mayCreateSeries, ruleInWords, seriesChips, stateClass, stateWord, winnersOf, backToBackState } from '@/lib/series';
import { useSession } from '@/lib/session';
import { when } from '@/lib/update';
import { useNow } from '@/lib/useNow';
import type { SeriesOccurrence, SeriesUpcoming, SeriesView } from '@/lib/types';
import { cn } from '@/lib/utils';

const seriesHref = (id: string) => `/series/${encodeURIComponent(id)}`;

function StateBadge({ state }: { state: SeriesView['state'] }) {
  return (
    <span className={cn('inline-flex h-6 shrink-0 items-center rounded-md bg-muted px-2 text-xs font-semibold', stateClass(state))} data-series-state>
      {stateWord(state)}
    </span>
  );
}

/** A moment in the viewer's zone, and in the series' zone when that is another one. */
function Moment({ iso, zone }: { iso: string; zone: string }) {
  const other = zone !== browserZone();
  return (
    <span>
      {when(iso)}
      {other && <span className="text-muted-foreground"> ({localClock(iso, zone)} {zone})</span>}
    </span>
  );
}

/** Every series the viewer may see, with its rule and next start (F34). */
export function SeriesListPage() {
  const { account, site } = useSession();
  const { data, error } = usePolled(seriesApi.list, 30_000, [account?.username]);
  const series = data ?? [];
  return (
    <div className="flex flex-col gap-4">
      <Problem text={error} />
      <Card>
        <CardHeader>
          <h1 className="font-semibold">{t('seriesPage.title')}</h1>
          <span className="text-muted-foreground text-sm">{series.length}</span>
        </CardHeader>
        {data && series.length === 0 && <CardContent className="text-muted-foreground text-sm">{t('seriesPage.none')}</CardContent>}
        <div className="divide-y divide-border text-sm">
          {series.map((each) => (
            <Link key={each.id} href={seriesHref(each.id)} className="flex flex-col gap-0.5 px-3 py-2 hover:bg-muted" data-series-row>
              <span className="flex flex-wrap items-center gap-2">
                <span className="font-medium">{each.name}</span>
                <StateBadge state={each.state} />
                {each.owner && <span className="text-muted-foreground">{t('seriesPage.by', { owner: each.owner })}</span>}
              </span>
              <span className="text-muted-foreground">
                {ruleInWords(each.rule, each.opensBeforeMinutes)}
                {each.state === 'active' && each.nextStart ? ` · ${t('seriesPage.next', { when: when(each.nextStart) })}` : ''}
              </span>
            </Link>
          ))}
        </div>
        {mayCreateSeries(account, site) && (
          <CardContent className="text-muted-foreground text-sm">
            {t('seriesPage.howNew')}
          </CardContent>
        )}
      </Card>
    </div>
  );
}

/** A series' page: its rule, the next starts with Skip, what became of the past ones, and its buttons (F34). */
export function SeriesPage({ id }: { id: string }) {
  const { account } = useSession();
  const [version, setVersion] = useState(0);
  const { data: series, error } = usePolled(() => seriesApi.get(id), 30_000, [id, account?.username, version]);
  const submit = useSubmit();
  // the countdown counts minutes; a running tournament's duration too
  const now = useNow(30_000, true);
  const act = (run: () => Promise<unknown>, confirmation?: string) => {
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    void submit.run(async () => {
      await run();
      setVersion((v) => v + 1);
    });
  };
  if (!series) {
    return <Problem text={error} />;
  }
  const manages = account != null && (account.admin || account.username === series.owner);
  const next = series.state === 'active' ? series.upcoming.find((upcoming) => !upcoming.skipped) : undefined;
  const winners = winnersOf(series.occurrences);
  return (
    <div className="flex flex-col gap-4">
      <Card>
        <div className={cn('grid gap-x-8 gap-y-4 px-5 py-4', next && 'lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]')} data-banner>
          <div className="flex min-w-0 flex-col gap-2">
            <Link href="/series" className="text-muted-foreground w-fit text-xs hover:text-foreground">
              {series.owner ? t('seriesPage.backBy', { owner: series.owner }) : t('seriesPage.back')}
            </Link>
            <div className="flex min-w-0 flex-wrap items-center gap-3">
              <h1 className="min-w-0 truncate text-3xl font-bold" title={series.name}>
                {series.name}
              </h1>
              <StateBadge state={series.state} />
            </div>
            <p className="text-lg" data-rule>
              {ruleInWords(series.rule, series.opensBeforeMinutes)}
            </p>
            {series.rule.backToBack && backToBackState(series.occurrences) && (
              <p className="text-info text-sm" data-back-to-back-state>
                {t('seriesPage.backToBack', { state: backToBackState(series.occurrences) })}
              </p>
            )}
            <div className="flex flex-wrap gap-1.5">
              {seriesChips(series).map((chip) => (
                <Chip key={chip}>{chip}</Chip>
              ))}
            </div>
          </div>
          {next && <NextStart next={next} zone={series.rule.zone} now={now} />}
        </div>
        {(manages || series.lateStartMinutes > 0) && (
          <div className="flex flex-wrap items-center gap-2 border-t border-border px-5 py-2.5">
            {manages && series.state !== 'ended' && (
              <Button variant="outline" onClick={() => navigate(`${seriesHref(id)}/edit`)}>
                {t('seriesPage.change')}
              </Button>
            )}
            {manages && series.state === 'active' && (
              <Button variant="outline" onClick={() => act(() => seriesApi.pause(id))} data-pause-series>
                {t('common.pause')}
              </Button>
            )}
            {manages && series.state === 'paused' && (
              <Button variant="outline" onClick={() => act(() => seriesApi.resume(id))} data-resume-series>
                {t('common.resume')}
              </Button>
            )}
            {manages && series.state !== 'ended' && (
              <Button
                variant="outline"
                onClick={() => act(() => seriesApi.end(id), t('seriesPage.endQuestion', { name: series.name }))}
              >
                {t('seriesPage.end')}
              </Button>
            )}
            {manages && series.occurrences.length === 0 && (
              <Button
                variant="outline"
                onClick={() =>
                  act(async () => {
                    await seriesApi.remove(id);
                    navigate('/series');
                  }, t('seriesPage.deleteQuestion', { name: series.name }))
                }
              >
                {t('seriesPage.delete')}
              </Button>
            )}
            <span className="text-muted-foreground ml-auto text-xs">
              {series.rule.backToBack
                ? t('seriesPage.backToBackRule')
                : t(series.waitForPrevious ? 'seriesPage.lateWait' : 'seriesPage.late', { minutes: series.lateStartMinutes })}
            </span>
          </div>
        )}
        {series.state === 'paused' && (
          <CardContent className="border-t border-border px-5 text-sm text-warning">
            {t('seriesPage.paused')}
          </CardContent>
        )}
        {series.warning && (
          <CardContent className="border-t border-border px-5 text-sm text-warning" data-series-warning>
            {series.warning}
          </CardContent>
        )}
        <Problem text={submit.failure} />
      </Card>
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <div className="flex flex-col gap-4">
          {series.state !== 'ended' && series.upcoming.length > 0 && (
            <Card>
              <CardHeader className="px-4">
                <h2 className="font-semibold">{t('seriesPage.comingUp')}</h2>
                {series.rule.zone !== browserZone() && <span className="text-muted-foreground text-xs">{t('seriesPage.inYourTime', { zone: series.rule.zone })}</span>}
              </CardHeader>
              <div className="divide-y divide-border text-sm">
                {series.upcoming.map((upcoming) => (
                  <UpcomingRow
                    key={upcoming.due ?? upcoming.name ?? 'next'}
                    upcoming={upcoming}
                    zone={series.rule.zone}
                    manages={manages && !series.rule.backToBack}
                    now={now}
                    onSkip={(skip) =>
                      upcoming.due &&
                      act(
                        () => (skip ? seriesApi.skip(id, upcoming.due!) : seriesApi.unskip(id, upcoming.due!)),
                        skip && upcoming.tournamentId ? t('seriesPage.skipQuestion', { name: upcoming.name ?? t('seriesPage.thisStart') }) : undefined,
                      )
                    }
                  />
                ))}
                {series.rule.backToBack && <div className="text-muted-foreground px-4 py-2 text-xs">{t('recurrence.oneAfterAnother')}</div>}
              </div>
            </Card>
          )}
        </div>
        <div className="flex flex-col gap-4">
          {winners.length > 0 && <Winners winners={winners} />}
          <Card>
            <CardHeader className="px-4">
              <h2 className="font-semibold">{t('seriesPage.tournaments')}</h2>
              <span className="text-muted-foreground text-sm">{series.occurrences.length}</span>
            </CardHeader>
            {series.occurrences.length === 0 ? (
              <CardContent className="text-muted-foreground px-4 text-sm">{t('seriesPage.noneYet')}</CardContent>
            ) : (
              <div className="divide-y divide-border">
                {series.occurrences.map((occurrence) => (
                  <OccurrenceRow key={occurrence.due} occurrence={occurrence} zone={series.rule.zone} now={now} />
                ))}
              </div>
            )}
          </Card>
        </div>
      </div>
    </div>
  );
}

/** The next start, big: a countdown, its tournament once open, and a way in. */
function NextStart({ next, zone, now }: { next: SeriesUpcoming; zone: string; now: number }) {
  const left = next.due ? countdown(next.due, now) : null;
  return (
    <div className="bg-muted flex items-center gap-5 self-end rounded-lg px-5 py-4" data-next-start>
      {left && (
        <div className="flex shrink-0 flex-col items-center">
          <span className="text-muted-foreground text-[11px] tracking-wide uppercase">{t('seriesPage.startsIn')}</span>
          <span className="text-4xl font-bold tabular-nums">{left.value}</span>
          <span className="text-muted-foreground text-xs">{left.unit}</span>
        </div>
      )}
      <div className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="flex min-w-0 items-center gap-2">
          <span className="truncate font-semibold">{next.name ?? t('seriesPage.nextStart')}</span>
          {next.tournamentId && <OccurrenceBadge kind="open">{t('seriesPage.badge.open')}</OccurrenceBadge>}
        </span>
        <span className="text-muted-foreground text-sm">
          {next.due ? <Moment iso={next.due} zone={zone} /> : t('seriesPage.startsWhen', { name: next.after ?? t('seriesPage.theOneBefore') })}
        </span>
        {!next.tournamentId && <span className="text-muted-foreground text-xs">{t('seriesPage.opens', { when: when(next.opensAt, now) })}</span>}
      </div>
      {next.tournamentId && (
        <Link
          href={`/tournaments/${encodeURIComponent(next.tournamentId)}`}
          className="bg-primary text-primary-foreground inline-flex h-9 shrink-0 items-center rounded-md px-4 text-sm font-medium hover:opacity-90"
        >
          {t('seriesPage.enter')}
        </Link>
      )}
    </div>
  );
}

function OccurrenceBadge({ kind, children }: { kind: 'live' | 'open' | 'finished' | 'muted' | 'error'; children: ReactNode }) {
  const tone = {
    live: 'bg-info-strong text-info-foreground',
    open: 'bg-card text-foreground border border-border',
    finished: 'bg-success/15 text-success',
    muted: 'bg-muted text-muted-foreground',
    error: 'bg-danger/15 text-danger',
  }[kind];
  return <span className={cn('inline-flex shrink-0 items-center justify-self-start rounded px-1.5 py-0.5 text-[11px] font-semibold uppercase', tone)}>{children}</span>;
}

/** An occurrence's badge: live blue, finished green, missed red (the server was down), the rest grey. */
function occurrenceBadge(occurrence: SeriesOccurrence): [string, 'live' | 'open' | 'finished' | 'muted' | 'error'] {
  if (occurrence.state === 'missed') {
    return [t('seriesPage.badge.missed'), 'error'];
  }
  if (occurrence.state === 'skipped') {
    return [t('seriesPage.badge.skipped'), 'muted'];
  }
  switch (occurrence.status) {
    case 'running':
      return [t('seriesPage.badge.live'), 'live'];
    case 'registering':
      return [t('seriesPage.badge.open'), 'open'];
    case 'finished':
      return [t('seriesPage.badge.finished'), 'finished'];
    case 'cancelled':
      return [t('seriesPage.badge.cancelled'), 'muted'];
    default:
      return [t('seriesPage.badge.deleted'), 'muted'];
  }
}

function OccurrenceRow({ occurrence, zone, now }: { occurrence: SeriesOccurrence; zone: string; now: number }) {
  const [word, kind] = occurrenceBadge(occurrence);
  const duration = occurrence.state === 'opened' ? durationShort(occurrence, now) : null;
  const details = [occurrence.state === 'opened' ? t('seriesPage.entries', { count: occurrence.entries }) : null, duration].filter(Boolean).join(' · ');
  const body = (
    <>
      <OccurrenceBadge kind={kind}>{word}</OccurrenceBadge>
      <span className="min-w-0">
        <span className="block truncate font-semibold">{occurrence.name ?? <Moment iso={occurrence.due} zone={zone} />}</span>
        {occurrence.note ? (
          <span className={cn('block text-xs', occurrence.state === 'missed' ? 'text-danger' : 'text-muted-foreground')}>{occurrence.note}</span>
        ) : (
          details && <span className={cn('block text-xs', occurrence.status === 'running' ? 'text-info' : 'text-muted-foreground')}>{details}</span>
        )}
      </span>
      {occurrence.winner ? (
        <span className="min-w-0 text-right">
          <span className="text-muted-foreground block text-xs">{t('seriesPage.winner')}</span>
          <b className="block truncate">{occurrence.winner}</b>
        </span>
      ) : (
        <span />
      )}
    </>
  );
  const row = 'grid grid-cols-[5.5rem_minmax(0,1fr)_minmax(0,auto)] items-center gap-4 px-4 py-2.5 text-sm';
  return occurrence.tournamentId ? (
    <Link href={`/tournaments/${encodeURIComponent(occurrence.tournamentId)}`} className={cn(row, 'hover:bg-muted')} data-occurrence>
      {body}
    </Link>
  ) : (
    <div className={cn(row, 'text-muted-foreground')} data-occurrence>
      {body}
    </div>
  );
}

/** Who won the series' tournaments, most wins first, as bars. */
function Winners({ winners }: { winners: { name: string; wins: number }[] }) {
  const most = winners[0].wins;
  return (
    <Card data-winners>
      <CardHeader className="px-4">
        <h2 className="font-semibold">{t('seriesPage.winners')}</h2>
        <span className="text-muted-foreground text-xs">{t('seriesPage.won')}</span>
      </CardHeader>
      <div className="divide-y divide-border">
        {winners.slice(0, 5).map((winner, index) => (
          <div key={winner.name} className="grid grid-cols-[1.5rem_minmax(0,1fr)_minmax(4rem,10rem)_2.5rem] items-center gap-3 px-4 py-2 text-sm">
            <PlaceNumber place={1 + winners.filter((other) => other.wins > winner.wins).length} />
            <span className="truncate font-semibold">{winner.name}</span>
            <span className="bg-track block h-2 overflow-hidden rounded-full">
              <span className={cn('block h-full rounded-full', index === 0 ? 'bg-primary' : 'bg-primary/60')} style={{ width: `${(100 * winner.wins) / most}%` }} />
            </span>
            <span className="text-right font-semibold tabular-nums">{winner.wins}×</span>
          </div>
        ))}
      </div>
    </Card>
  );
}

function UpcomingRow({
  upcoming,
  zone,
  manages,
  now,
  onSkip,
}: {
  upcoming: SeriesUpcoming;
  zone: string;
  manages: boolean;
  now: number;
  onSkip: (skip: boolean) => void;
}) {
  if (!upcoming.due) {
    // back to back (F45): it starts when the running one ends
    return (
      <div className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-3 px-4 py-2" data-upcoming>
        <span className="min-w-0">
          <span className="font-medium">{upcoming.name}</span>
          <span className="text-muted-foreground block text-xs">
            {t(upcoming.tournamentId ? 'seriesPage.startsWhenOpen' : 'seriesPage.startsWhen', { name: upcoming.after ?? t('seriesPage.theOneBefore') })}
          </span>
        </span>
        {upcoming.tournamentId ? (
          <Link href={`/tournaments/${encodeURIComponent(upcoming.tournamentId)}`} className="text-brand text-sm font-medium">
            {t('seriesPage.enter')}
          </Link>
        ) : (
          <OccurrenceBadge kind="muted">{t('seriesPage.badge.planned')}</OccurrenceBadge>
        )}
      </div>
    );
  }
  const date = new Date(upcoming.due);
  return (
    <div className={cn('grid grid-cols-[3.25rem_minmax(0,1fr)_auto_auto] items-center gap-3 px-4 py-2', upcoming.skipped && 'text-muted-foreground')} data-upcoming>
      <span className="bg-muted flex flex-col items-center rounded-md py-1 leading-tight">
        <span className="text-muted-foreground text-[10px] uppercase">{date.toLocaleDateString(locale(), { weekday: 'short' })}</span>
        <span className={cn('font-bold tabular-nums', upcoming.skipped && 'line-through')}>{date.getDate()}</span>
      </span>
      <span className="min-w-0">
        <Moment iso={upcoming.due} zone={zone} />
        <span className="text-muted-foreground block text-xs">
          {upcoming.skipped ? t('seriesPage.skipped') : upcoming.tournamentId ? t('seriesPage.openForEntries') : t('seriesPage.opens', { when: when(upcoming.opensAt, now) })}
        </span>
      </span>
      {upcoming.tournamentId && !upcoming.skipped ? (
        <Link href={`/tournaments/${encodeURIComponent(upcoming.tournamentId)}`} className="text-brand text-sm font-medium">
          {t('seriesPage.enter')}
        </Link>
      ) : (
        <OccurrenceBadge kind="muted">{upcoming.skipped ? t('seriesPage.badge.skipped') : t('seriesPage.badge.planned')}</OccurrenceBadge>
      )}
      {manages ? (
        <Button variant="ghost" className="h-7 text-xs" onClick={() => onSkip(!upcoming.skipped)} data-skip>
          {upcoming.skipped ? t('seriesPage.unskip') : t('seriesPage.skip')}
        </Button>
      ) : (
        <span />
      )}
    </div>
  );
}
