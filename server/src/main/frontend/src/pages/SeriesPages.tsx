import { useEffect, useState } from 'react';
import { Field, input, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { seriesApi, tournamentsApi, usePolled } from '@/lib/api';
import { durationShort } from '@/lib/duration';
import { clockTime } from '@/lib/pause';
import { navigate } from '@/lib/router';
import {
  browserZone,
  defaultRule,
  localClock,
  mayCreateSeries,
  parseTimes,
  ruleInWords,
  stateClass,
  stateWord,
  templateOf,
  WEEKDAYS,
} from '@/lib/series';
import { useSession } from '@/lib/session';
import { when } from '@/lib/update';
import { useNow } from '@/lib/useNow';
import type { SeriesRequest, SeriesRule, SeriesUpcoming, SeriesView, TournamentSettings } from '@/lib/types';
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

interface RecurrenceForm {
  name: string;
  days: string[];
  times: string;
  zone: string;
  first: string;
  last: string;
  opensBefore: string;
  lateStart: string;
  waitForPrevious: boolean;
}

function formOf(name: string, rule: SeriesRule, opensBefore: number, lateStart: number, waitForPrevious: boolean): RecurrenceForm {
  return {
    name,
    days: rule.days,
    times: rule.times.join(', '),
    zone: rule.zone,
    first: rule.first,
    last: rule.last ?? '',
    opensBefore: String(opensBefore),
    lateStart: String(lateStart),
    waitForPrevious,
  };
}

function ruleOf(form: RecurrenceForm): SeriesRule {
  return { days: form.days, times: parseTimes(form.times), zone: form.zone.trim(), first: form.first, last: form.last || null };
}

const DAY_LABELS: Record<string, string> = { mon: 'Mon', tue: 'Tue', wed: 'Wed', thu: 'Thu', fri: 'Fri', sat: 'Sat', sun: 'Sun' };

/**
 * The recurrence settings of a series (F34): a new series from a tournament (`from`, Make recurring) or a change of a
 * series (`id`). Only the recurrence: the template is the tournament's settings, and how a form shows both is left to
 * the redesign of the tournament form (Peter, 2026-12-14).
 */
export function SeriesFormPage({ id, from }: { id?: string; from?: string }) {
  const { account, loaded } = useSession();
  const [template, setTemplate] = useState<TournamentSettings | null>(null);
  const [form, setForm] = useState<RecurrenceForm | null>(null);
  const [loadFailure, setLoadFailure] = useState<string | null>(null);
  const [preview, setPreview] = useState<SeriesUpcoming[]>([]);
  const submit = useSubmit();
  useEffect(() => {
    if (!loaded) {
      return;
    }
    if (id) {
      seriesApi
        .get(id)
        .then((series) => {
          setTemplate(series.settings);
          setForm(formOf(series.name, series.rule, series.opensBeforeMinutes, series.lateStartMinutes, series.waitForPrevious));
        })
        .catch((error: Error) => setLoadFailure(error.message));
    } else if (from) {
      tournamentsApi
        .get(from)
        .then((view) => {
          const settings = templateOf(view.settings, account?.username ?? null, view.start?.seriesId != null);
          setTemplate(settings);
          setForm(formOf(settings.name, defaultRule(), 60, 30, true));
        })
        .catch((error: Error) => setLoadFailure(error.message));
    }
  }, [id, from, loaded, account?.username]);
  const rule = form ? ruleOf(form) : null;
  const opensBefore = form ? Number(form.opensBefore) : 0;
  const ruleKey = JSON.stringify(rule) + opensBefore;
  useEffect(() => {
    if (!rule || !account) {
      return;
    }
    const timer = window.setTimeout(
      () =>
        seriesApi
          .preview(rule, opensBefore)
          .then(setPreview)
          .catch(() => setPreview([])),
      300,
    );
    return () => window.clearTimeout(timer);
    // the rule is rebuilt on every render; its JSON says when it changed
  }, [ruleKey, account?.username]);
  if (loadFailure) {
    return <Problem text={loadFailure} />;
  }
  if (!form || !template || !rule) {
    return null;
  }
  const set = (change: Partial<RecurrenceForm>) => setForm({ ...form, ...change });
  const problem = (field: string) => submit.problems[field];
  const save = () =>
    void submit.run(async () => {
      const request: SeriesRequest = {
        name: form.name.trim(),
        settings: template,
        rule,
        opensBeforeMinutes: Number(form.opensBefore),
        lateStartMinutes: Number(form.lateStart),
        waitForPrevious: form.waitForPrevious,
      };
      const saved = id ? await seriesApi.update(id, request) : await seriesApi.create(request);
      navigate(seriesHref(saved.id));
    });
  const back = id ? seriesHref(id) : `/tournaments/${encodeURIComponent(from ?? '')}`;
  return (
    <Card className="mx-auto max-w-xl">
      <CardHeader className="flex-col items-stretch gap-1">
        <Link href={back} className="text-muted-foreground text-xs hover:underline">
          ← Back
        </Link>
        <h1 className="font-semibold">{id ? 'Change the series' : 'Make recurring'}</h1>
        <span className="text-muted-foreground text-xs">
          {id
            ? 'Changes apply to tournaments that have not opened yet.'
            : 'Each tournament of the series gets the settings of this tournament, its engines and its open slots.'}
        </span>
      </CardHeader>
      <CardContent className="flex flex-col gap-3 py-3">
        <Problem text={submit.failure} />
        <Field label="Name" problem={problem('name')} hint="Each tournament is named after it with its date, such as “Daily Blitz 2026-12-15”.">
          <input className={input} value={form.name} onChange={(event) => set({ name: event.target.value })} />
        </Field>
        <div className="flex flex-col gap-1 text-sm">
          <span className="font-medium">Days</span>
          <div className="flex flex-wrap gap-1">
            {WEEKDAYS.map((day) => {
              const on = form.days.includes(day);
              return (
                <Button
                  key={day}
                  variant={on ? 'default' : 'outline'}
                  aria-pressed={on}
                  onClick={() => set({ days: on ? form.days.filter((each) => each !== day) : WEEKDAYS.filter((each) => each === day || form.days.includes(each)) })}
                >
                  {DAY_LABELS[day]}
                </Button>
              );
            })}
          </div>
          {problem('rule.days') && <span className="text-xs text-danger">{problem('rule.days')}</span>}
        </div>
        <Field label="Times" problem={problem('rule.times')} hint="Local times HH:MM, separated by commas.">
          <input className={input} value={form.times} onChange={(event) => set({ times: event.target.value })} />
        </Field>
        <Field label="Time zone" problem={problem('rule.zone')} hint="An IANA zone such as Europe/Zurich; 20:00 stays 20:00 there in summer and winter.">
          <input className={input} value={form.zone} onChange={(event) => set({ zone: event.target.value })} />
        </Field>
        <div className="grid grid-cols-2 gap-3">
          <Field label="First start" problem={problem('rule.first')}>
            <input type="date" className={input} value={form.first} onChange={(event) => set({ first: event.target.value })} />
          </Field>
          <Field label="Last start" problem={problem('rule.last')} hint="Empty: none.">
            <input type="date" className={input} value={form.last} onChange={(event) => set({ last: event.target.value })} />
          </Field>
        </div>
        <div className="grid grid-cols-2 gap-3">
          <Field label="Opens before (min)" problem={problem('opensBeforeMinutes')} hint="When entries open, before each start.">
            <input inputMode="numeric" className={input} value={form.opensBefore} onChange={(event) => set({ opensBefore: event.target.value })} />
          </Field>
          <Field label="Late start allowed (min)" problem={problem('lateStartMinutes')} hint="Then a start that cannot happen is cancelled.">
            <input inputMode="numeric" className={input} value={form.lateStart} onChange={(event) => set({ lateStart: event.target.value })} />
          </Field>
        </div>
        {account?.admin && (
          <div className="flex flex-col gap-1">
            <Switch checked={form.waitForPrevious} label="Wait for the previous one" onCheckedChange={(checked) => set({ waitForPrevious: checked })} />
            <span className="text-muted-foreground text-xs">Admins run several tournaments at once; on, each one starts only once the one before has ended.</span>
          </div>
        )}
        {preview.length > 0 && (
          <div className="flex flex-col gap-1 text-sm" data-preview>
            <span className="font-medium">Next starts</span>
            {preview.map((upcoming) => (
              <span key={upcoming.due} className="text-muted-foreground">
                {when(upcoming.due)}
                {form.zone.trim() !== browserZone() ? ` (${localClock(upcoming.due, form.zone.trim())} ${form.zone.trim()})` : ''}, opens at{' '}
                {clockTime(upcoming.opensAt)}
              </span>
            ))}
          </div>
        )}
        <div className="flex justify-end gap-2">
          <Button variant="outline" onClick={() => navigate(back)}>
            Cancel
          </Button>
          <Button disabled={submit.busy} onClick={save}>
            {id ? 'Save' : 'Create series'}
          </Button>
        </div>
      </CardContent>
    </Card>
  );
}
