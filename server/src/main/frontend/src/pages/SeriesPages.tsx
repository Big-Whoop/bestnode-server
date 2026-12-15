import { useState } from 'react';
import { Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { seriesApi, usePolled } from '@/lib/api';
import { durationShort } from '@/lib/duration';
import { navigate } from '@/lib/router';
import { browserZone, localClock, mayCreateSeries, ruleInWords, stateClass, stateWord } from '@/lib/series';
import { useSession } from '@/lib/session';
import { when } from '@/lib/update';
import { useNow } from '@/lib/useNow';
import type { SeriesUpcoming, SeriesView } from '@/lib/types';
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
          <h1 className="font-semibold">Series</h1>
          <span className="text-muted-foreground text-sm">{series.length}</span>
        </CardHeader>
        {data && series.length === 0 && <CardContent className="text-muted-foreground text-sm">No series yet.</CardContent>}
        <div className="divide-y divide-border text-sm">
          {series.map((each) => (
            <Link key={each.id} href={seriesHref(each.id)} className="flex flex-col gap-0.5 px-3 py-2 hover:bg-muted" data-series-row>
              <span className="flex flex-wrap items-center gap-2">
                <span className="font-medium">{each.name}</span>
                <StateBadge state={each.state} />
                {each.owner && <span className="text-muted-foreground">by {each.owner}</span>}
              </span>
              <span className="text-muted-foreground">
                {ruleInWords(each.rule, each.opensBeforeMinutes)}
                {each.state === 'active' && each.nextStart ? ` · next ${when(each.nextStart)}` : ''}
              </span>
            </Link>
          ))}
        </div>
        {mayCreateSeries(account, site) && (
          <CardContent className="text-muted-foreground text-sm">
            A new series starts from a tournament: open one and press Make recurring.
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
  const now = useNow(30_000, series?.occurrences.some((occurrence) => occurrence.status === 'running') ?? false);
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
  return (
    <div className="flex flex-col gap-4">
      <Card>
        <CardHeader className="flex-col items-stretch gap-3">
          <Link href="/series" className="text-muted-foreground text-xs hover:underline">
            ← Series
          </Link>
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="text-lg font-semibold">{series.name}</h1>
            <StateBadge state={series.state} />
            {series.owner && <span className="text-muted-foreground text-sm">by {series.owner}</span>}
          </div>
          <p className="text-sm" data-rule>
            {ruleInWords(series.rule, series.opensBeforeMinutes)}
          </p>
          <p className="text-muted-foreground text-xs">
            A start may be up to {series.lateStartMinutes} min late
            {series.waitForPrevious ? '; each one waits until the one before has ended' : ''}.
          </p>
          {manages && (
            <div className="flex flex-wrap items-center gap-2">
              {series.state !== 'ended' && (
                <Button variant="outline" onClick={() => navigate(`${seriesHref(id)}/edit`)}>
                  Change
                </Button>
              )}
              {series.state === 'active' && (
                <Button variant="outline" onClick={() => act(() => seriesApi.pause(id))} data-pause-series>
                  Pause
                </Button>
              )}
              {series.state === 'paused' && (
                <Button variant="outline" onClick={() => act(() => seriesApi.resume(id))} data-resume-series>
                  Resume
                </Button>
              )}
              {series.state !== 'ended' && (
                <Button
                  variant="outline"
                  onClick={() => act(() => seriesApi.end(id), `End ${series.name}? No further tournament opens; an open one stays.`)}
                >
                  End
                </Button>
              )}
              {series.occurrences.length === 0 && (
                <Button
                  variant="outline"
                  onClick={() =>
                    act(async () => {
                      await seriesApi.remove(id);
                      navigate('/series');
                    }, `Delete ${series.name}?`)
                  }
                >
                  Delete
                </Button>
              )}
            </div>
          )}
        </CardHeader>
        {series.state === 'paused' && (
          <CardContent className="text-sm text-warning">Paused: no tournament opens until it is resumed; the starts in between are not made up.</CardContent>
        )}
        {series.warning && (
          <CardContent className="text-sm text-warning" data-series-warning>
            {series.warning}
          </CardContent>
        )}
        <Problem text={submit.failure} />
      </Card>
      {series.state !== 'ended' && series.upcoming.length > 0 && (
        <Card>
          <CardHeader>
            <h2 className="font-semibold">Next starts</h2>
          </CardHeader>
          <div className="divide-y divide-border text-sm">
            {series.upcoming.map((upcoming) => (
              <UpcomingRow
                key={upcoming.due}
                upcoming={upcoming}
                zone={series.rule.zone}
                manages={manages}
                onSkip={(skip) =>
                  act(
                    () => (skip ? seriesApi.skip(id, upcoming.due) : seriesApi.unskip(id, upcoming.due)),
                    skip && upcoming.tournamentId ? `Skip ${upcoming.name ?? 'this start'}? Its open tournament is cancelled.` : undefined,
                  )
                }
              />
            ))}
          </div>
        </Card>
      )}
      <Card>
        <CardHeader>
          <h2 className="font-semibold">Tournaments</h2>
          <span className="text-muted-foreground text-sm">{series.occurrences.length}</span>
        </CardHeader>
        {series.occurrences.length === 0 ? (
          <CardContent className="text-muted-foreground text-sm">None yet.</CardContent>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="text-muted-foreground text-left text-xs">
                <tr>
                  <th className="px-3 py-1 font-medium">Date</th>
                  <th className="px-3 py-1 font-medium">Status</th>
                  <th className="px-3 py-1 text-right font-medium">Entries</th>
                  <th className="px-3 py-1 text-right font-medium">Duration</th>
                  <th className="px-3 py-1 font-medium">Winner</th>
                  <th className="px-3 py-1 font-medium">Note</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border">
                {series.occurrences.map((occurrence) => (
                  <tr key={occurrence.due} className={occurrence.state === 'opened' ? undefined : 'text-muted-foreground'} data-occurrence>
                    <td className="px-3 py-1.5">
                      {occurrence.tournamentId ? (
                        <Link href={`/tournaments/${encodeURIComponent(occurrence.tournamentId)}`} className="underline">
                          {occurrence.name ?? when(occurrence.due)}
                        </Link>
                      ) : (
                        <Moment iso={occurrence.due} zone={series.rule.zone} />
                      )}
                    </td>
                    <td className="px-3 py-1.5">{occurrence.state === 'opened' ? occurrence.status ?? 'deleted' : occurrence.state}</td>
                    <td className="px-3 py-1.5 text-right tabular-nums">{occurrence.state === 'opened' ? occurrence.entries : ''}</td>
                    <td className={cn('px-3 py-1.5 text-right tabular-nums', occurrence.status === 'running' && 'text-info')} data-duration>
                      {(occurrence.state === 'opened' && durationShort(occurrence, now)) || ''}
                    </td>
                    <td className="px-3 py-1.5">{occurrence.winner ?? ''}</td>
                    <td className="px-3 py-1.5 text-danger">{occurrence.note ?? ''}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  );
}

function UpcomingRow({
  upcoming,
  zone,
  manages,
  onSkip,
}: {
  upcoming: SeriesUpcoming;
  zone: string;
  manages: boolean;
  onSkip: (skip: boolean) => void;
}) {
  return (
    <div className={cn('flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-1.5', upcoming.skipped && 'text-muted-foreground')} data-upcoming>
      <span className="min-w-0 flex-1">
        <Moment iso={upcoming.due} zone={zone} />
        {upcoming.skipped && <span> · skipped</span>}
        {upcoming.tournamentId ? (
          <>
            {' · '}
            <Link href={`/tournaments/${encodeURIComponent(upcoming.tournamentId)}`} className="underline">
              open for entries
            </Link>
          </>
        ) : (
          !upcoming.skipped && <span className="text-muted-foreground"> · opens {when(upcoming.opensAt)}</span>
        )}
      </span>
      {manages && (
        <Button variant="ghost" onClick={() => onSkip(!upcoming.skipped)} data-skip>
          {upcoming.skipped ? 'Unskip' : 'Skip'}
        </Button>
      )}
    </div>
  );
}
