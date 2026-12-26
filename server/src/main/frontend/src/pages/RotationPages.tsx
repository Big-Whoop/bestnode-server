import { useEffect, useState } from 'react';
import { Field, input, Problem, useSubmit } from '@/components/Form';
import { Link } from '@/components/Link';
import { Order } from '@/components/RotationsCard';
import { Moment, OccurrenceBadge, OccurrenceRow, StateBadge } from '@/components/SeriesParts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { Chip, Segments } from '@/components/ui/segments';
import { Switch } from '@/components/ui/switch';
import { rotationsApi, seriesApi, tournamentsApi, usePolled } from '@/lib/api';
import { durationShort } from '@/lib/duration';
import { t } from '@/lib/i18n';
import {
  comesNext,
  eligible,
  type FirstStart,
  moved,
  openWithEntries,
  playsFirst,
  type RotationForm,
  rotationFormOf,
  rotationRequestOf,
  rotationRule,
  withMember,
} from '@/lib/rotation';
import { navigate } from '@/lib/router';
import { andList } from '@/lib/pause';
import { browserZone, mayCreateSeries } from '@/lib/series';
import { useSession } from '@/lib/session';
import type { RotationMember, RotationOpen, RotationView } from '@/lib/types';
import { useNow } from '@/lib/useNow';
import { cn } from '@/lib/utils';

const rotationHref = (id: string) => `/rotations/${encodeURIComponent(id)}`;
const tournamentHref = (id: string) => `/tournaments/${encodeURIComponent(id)}`;

/** A rotation's page (F52): what runs and what comes next, the series in their order, and its last tournaments. */
export function RotationPage({ id }: { id: string }) {
  const { account } = useSession();
  const [version, setVersion] = useState(0);
  const { data: rotation, error } = usePolled(() => rotationsApi.get(id), 10_000, [id, account?.username, version]);
  const submit = useSubmit();
  const now = useNow(30_000, true);
  const act = (run: () => Promise<unknown>, confirmation?: string | null) => {
    if (submit.busy) {
      return;
    }
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    void submit.run(async () => {
      await run();
      setVersion((v) => v + 1);
    });
  };
  if (!rotation) {
    return <Problem text={error} />;
  }
  const manages = account != null && rotation.state !== 'ended' && (account.admin || account.username === rotation.owner);
  // an open tournament with entries is played before what the change asks for
  const first = (wanted: string | null) => {
    const name = playsFirst(rotation, wanted);
    return name && t('rotation.playsFirstQuestion', { name });
  };
  const next = comesNext(rotation);
  const nobody = rotation.state === 'active' && !rotation.members.some((each) => each.active);
  return (
    <div className="flex flex-col gap-4">
      <Card>
        <div className="grid gap-x-8 gap-y-4 px-5 py-4 lg:grid-cols-2" data-banner>
          <div className="flex min-w-0 flex-col gap-2">
            <Link href="/series" className="text-muted-foreground w-fit text-xs hover:text-foreground">
              {rotation.owner ? t('seriesPage.backBy', { owner: rotation.owner }) : t('seriesPage.back')}
            </Link>
            <div className="flex min-w-0 flex-wrap items-center gap-3">
              <h1 className="min-w-0 truncate text-3xl font-bold" title={rotation.name}>
                {rotation.name}
              </h1>
              <StateBadge state={rotation.state} />
            </div>
            <p className="text-muted-foreground" data-order>
              <Order rotation={rotation} />
            </p>
            <p className="text-muted-foreground text-xs">{rotationRule(rotation)}</p>
          </div>
          <div className="flex flex-col gap-2 self-end">
            {rotation.running.map((each) => (
              <Now key={each.id} href={tournamentHref(each.id)} name={each.name} line={durationShort({ ...each, status: 'running' }, now)} kind="live" way={t('rotation.watch')} />
            ))}
            {rotation.open.map((each) => (
              <Now key={each.id} href={tournamentHref(each.id)} name={each.name} line={<OpenLine open={each} />} kind="open" way={t('seriesPage.enter')} />
            ))}
            {rotation.running.length + rotation.open.length === 0 && !nobody && rotation.state === 'active' && (
              <p className="bg-muted text-muted-foreground rounded-lg px-5 py-4 text-sm">{t('rotation.opensSoon')}</p>
            )}
          </div>
        </div>
        {manages && (
          <div className="border-border flex flex-wrap items-center gap-2 border-t px-5 py-2.5">
            <Button variant="outline" onClick={() => navigate(`${rotationHref(id)}/edit`)}>
              {t('seriesPage.change')}
            </Button>
            {rotation.state === 'active' ? (
              <Button variant="outline" onClick={() => act(() => rotationsApi.pause(id))} data-pause-rotation>
                {t('common.pause')}
              </Button>
            ) : (
              <Button variant="outline" onClick={() => act(() => rotationsApi.resume(id))} data-resume-rotation>
                {t('common.resume')}
              </Button>
            )}
            <Button variant="outline" onClick={() => act(() => rotationsApi.end(id), t('rotation.endQuestion', { name: rotation.name }))}>
              {t('seriesPage.end')}
            </Button>
          </div>
        )}
        {rotation.state === 'paused' && <CardContent className="border-border text-warning border-t px-5 text-sm">{t('rotation.paused')}</CardContent>}
        {nobody && (
          <CardContent className="border-border text-warning border-t px-5 text-sm" data-nobody>
            {t('rotation.nobody')}
          </CardContent>
        )}
        <Problem text={submit.failure ?? submit.failed?.failure.reason} />
      </Card>
      <div className="grid items-start gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader className="px-4">
            <h2 className="font-semibold">{t('rotation.series')}</h2>
            <span className="text-muted-foreground text-xs">{t('rotation.oneTurn')}</span>
          </CardHeader>
          {rotation.members.length === 0 ? (
            <CardContent className="text-muted-foreground px-4 text-sm">{t('rotation.free')}</CardContent>
          ) : (
            <ol className="divide-border divide-y text-sm">
              {rotation.members.map((each, index) => (
                <MemberRow
                  key={each.seriesId}
                  place={index + 1}
                  member={each}
                  running={rotation.running.some((one) => one.seriesId === each.seriesId)}
                  open={rotation.open.find((one) => one.seriesId === each.seriesId)}
                  next={next === each.seriesId}
                  manages={manages}
                  busy={submit.busy}
                  onActive={(active) => act(() => switchMember(id, each.seriesId, active), active || next !== each.seriesId ? null : first(null))}
                  onNext={() => act(() => rotationsApi.next(id, each.seriesId), first(each.seriesId))}
                />
              ))}
            </ol>
          )}
        </Card>
        <Card>
          <CardHeader className="px-4">
            <h2 className="font-semibold">{t('seriesPage.tournaments')}</h2>
            <span className="text-muted-foreground text-sm">{rotation.occurrences.length}</span>
          </CardHeader>
          {rotation.occurrences.length === 0 ? (
            <CardContent className="text-muted-foreground px-4 text-sm">{t('seriesPage.noneYet')}</CardContent>
          ) : (
            <div className="divide-border divide-y">
              {rotation.occurrences.map((occurrence) => (
                <OccurrenceRow key={occurrence.tournamentId ?? occurrence.due} occurrence={occurrence} zone={browserZone()} now={now} />
              ))}
            </div>
          )}
        </Card>
      </div>
    </div>
  );
}

/** Switches one series as the rotation stands now, not as the page loaded it last: another switch may just have changed. */
async function switchMember(id: string, seriesId: string, active: boolean) {
  return rotationsApi.update(id, withMember(await rotationsApi.get(id), seriesId, active));
}

/** A running or open tournament of the rotation, with the way in. */
function Now({ href, name, line, kind, way }: { href: string; name: string; line: React.ReactNode; kind: 'live' | 'open'; way: string }) {
  return (
    <div className="bg-muted flex items-center gap-4 rounded-lg px-5 py-3" data-now={kind}>
      <span className="flex min-w-0 flex-1 flex-col gap-0.5">
        <span className="flex min-w-0 items-center gap-2">
          <OccurrenceBadge kind={kind}>{t(kind === 'live' ? 'seriesPage.badge.live' : 'seriesPage.badge.open')}</OccurrenceBadge>
          <span className="truncate font-semibold">{name}</span>
        </span>
        <span className="text-muted-foreground text-sm">{line}</span>
      </span>
      <Link
        href={href}
        className={cn(
          'inline-flex h-8 shrink-0 items-center rounded-md px-3 text-sm font-medium',
          kind === 'live' ? 'border-border bg-background border hover:bg-card' : 'bg-primary text-primary-foreground hover:opacity-90',
        )}
      >
        {way}
      </Link>
    </div>
  );
}

/** When an open tournament starts, or why it waits. */
function OpenLine({ open }: { open: RotationOpen }) {
  const entries = t('seriesPage.entries', { count: open.entries });
  return (
    <>
      {open.waits ? (
        t('seriesPage.startsWhen', { name: open.after ?? t('seriesPage.theOneBefore') })
      ) : open.waitingReason ? (
        <span className="text-warning">{t('series.start.waiting', { reason: open.waitingReason })}</span>
      ) : open.startsAt ? (
        <>
          {t('rotation.starts')} <Moment iso={open.startsAt} zone={browserZone()} />
        </>
      ) : (
        t('rotation.startsNow')
      )}
      {' · '}
      {entries}
    </>
  );
}

function MemberRow({
  place,
  member,
  running,
  open,
  next,
  manages,
  busy,
  onActive,
  onNext,
}: {
  place: number;
  member: RotationMember;
  running: boolean;
  open?: RotationOpen;
  next: boolean;
  manages: boolean;
  busy: boolean;
  onActive: (active: boolean) => void;
  onNext: () => void;
}) {
  return (
    <li className="flex items-center gap-3 px-4 py-2" data-member={member.name}>
      <span className="text-muted-foreground w-4 shrink-0 text-right tabular-nums">{place}</span>
      <span className="min-w-0 flex-1">
        <span className="flex min-w-0 flex-wrap items-center gap-2">
          <Link href={`/series/${encodeURIComponent(member.seriesId)}`} className={cn('truncate font-semibold hover:underline', !member.active && 'text-muted-foreground')}>
            {member.name}
          </Link>
          {running && <OccurrenceBadge kind="live">{t('seriesPage.badge.live')}</OccurrenceBadge>}
          {next && <OccurrenceBadge kind="open">{t('rotation.badge.next')}</OccurrenceBadge>}
          {open?.passedOver && <OccurrenceBadge kind="muted">{t('rotation.badge.waiting')}</OccurrenceBadge>}
          {!member.active && <OccurrenceBadge kind="muted">{t('rotation.badge.out')}</OccurrenceBadge>}
        </span>
        {member.problem ? (
          <span className="text-warning block text-xs" data-member-problem>
            {t('rotation.problem', { reason: member.problem })}
          </span>
        ) : (
          member.lastWinner && <span className="text-muted-foreground block text-xs">{t('rotation.lastWinner', { name: member.lastWinner })}</span>
        )}
      </span>
      {manages && member.active && !next && (
        <Button variant="ghost" className="h-7 shrink-0 text-xs" disabled={busy} onClick={onNext} data-play-next>
          {t('rotation.playNext')}
        </Button>
      )}
      {manages && <Switch small checked={member.active} label="" ariaLabel={t('rotation.takesPart', { name: member.name })} onCheckedChange={onActive} />}
    </li>
  );
}

/** Creates a rotation, or changes one (F52). */
export function RotationFormPage({ id }: { id?: string }) {
  const { account, site, loaded } = useSession();
  const [form, setForm] = useState<RotationForm>(() => rotationFormOf(null));
  const [rotation, setRotation] = useState<RotationView | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const submit = useSubmit();
  const { data: series, error } = usePolled(seriesApi.list, null, [account?.username]);
  const { data: running } = usePolled(() => tournamentsApi.listOf('running'), null, [account?.username]);
  useEffect(() => {
    if (!id) {
      return;
    }
    rotationsApi
      .get(id)
      .then((stored) => {
        setRotation(stored);
        setForm(rotationFormOf(stored));
      })
      .catch((problem: Error) => setFailure(problem.message));
  }, [id]);
  const set = (change: Partial<RotationForm>) => setForm((previous) => ({ ...previous, ...change }));
  if (!loaded || (id && !rotation)) {
    return <Problem text={failure} />;
  }
  if (!id && !mayCreateSeries(account, site)) {
    return <Problem text={t('rotation.mayNot')} />;
  }
  const owner = rotation ? (rotation.owner ?? null) : account?.yolo ? null : (account?.username ?? null);
  const choices = eligible(series ?? [], owner, id ?? null);
  const nameOf = (seriesId: string) => series?.find((each) => each.id === seriesId)?.name ?? rotation?.members.find((each) => each.seriesId === seriesId)?.name ?? '';
  const free = choices.filter((each) => !form.members.some((member) => member.seriesId === each.id));
  // a member's running tournament is waited for anyway; the first one may follow another of the viewer's
  const follows = (running ?? []).filter((each) => account?.admin || (each.owner ?? null) === owner);
  const followed = form.firstAfter && !follows.some((each) => each.id === form.firstAfter) ? form.firstAfter : null;
  // once it has played, only what is next can be chosen, no first start
  const started = rotation != null && running != null && !running.some((each) => each.id === rotation.firstAfter) && rotation.occurrences.some((each) => each.startedAt != null) && form.first !== 'at';
  const entered = openWithEntries(series ?? [], form.members);
  const firsts: { value: FirstStart; label: string }[] = [
    { value: 'soon', label: t('rotation.first.soon') },
    { value: 'at', label: t('rotation.first.at') },
    ...(follows.length > 0 || form.first === 'after' ? [{ value: 'after' as const, label: t('rotation.first.after') }] : []),
  ];
  const back = id ? rotationHref(id) : '/series';
  const problems = submit.problems;
  return (
    <form
      className="mx-auto flex max-w-2xl flex-col gap-4"
      onSubmit={(event) => {
        event.preventDefault();
        void submit.run(async () => {
          const request = rotationRequestOf(form);
          const saved = id ? await rotationsApi.update(id, request) : await rotationsApi.create(request);
          navigate(rotationHref(saved.id));
        });
      }}
      data-rotation-form
    >
      <Problem text={failure ?? error} />
      <Card>
        <CardHeader className="px-4">
          <h1 className="font-semibold">{id ? t('rotation.changeTitle') : t('rotation.new')}</h1>
        </CardHeader>
        <CardContent className="flex flex-col gap-4 px-4 py-4">
          <Field label={t('rotation.name')} problem={problems.name}>
            <input className={input} value={form.name} maxLength={60} placeholder={t('rotation.namePlaceholder')} onChange={(event) => set({ name: event.target.value })} />
          </Field>
          <div className="flex flex-col gap-2 text-sm">
            <span className="font-medium">{t('rotation.series')}</span>
            <span className="text-muted-foreground text-xs">{t('rotation.seriesHint')}</span>
            {form.members.length > 0 && (
              <ol className="border-border divide-border divide-y rounded-md border">
                {form.members.map((member, index) => {
                  const name = nameOf(member.seriesId);
                  const change = (active: boolean) =>
                    set({
                      members: form.members.map((each) => (each === member ? { ...each, active } : each)),
                      ...(!active && form.startWith === member.seriesId && { startWith: '' }),
                    });
                  return (
                    <li key={member.seriesId} className="flex items-center gap-2 px-3 py-1.5" data-form-member={name}>
                      <span className="text-muted-foreground w-4 shrink-0 text-right tabular-nums">{index + 1}</span>
                      <span className={cn('min-w-0 flex-1 truncate font-medium', !member.active && 'text-muted-foreground')}>{name}</span>
                      <Switch small checked={member.active} label="" ariaLabel={t('rotation.takesPart', { name })} onCheckedChange={change} />
                      <Button type="button" variant="ghost" className="w-8 px-0" disabled={index === 0} aria-label={t('rotation.up', { name })} onClick={() => set({ members: moved(form.members, index, -1) })}>
                        ↑
                      </Button>
                      <Button type="button" variant="ghost" className="w-8 px-0" disabled={index === form.members.length - 1} aria-label={t('rotation.down', { name })} onClick={() => set({ members: moved(form.members, index, 1) })}>
                        ↓
                      </Button>
                      <Button
                        type="button"
                        variant="ghost"
                        className="w-8 px-0"
                        aria-label={t('rotation.remove', { name })}
                        onClick={() => set({ members: form.members.filter((each) => each !== member), ...(form.startWith === member.seriesId && { startWith: '' }) })}
                      >
                        ×
                      </Button>
                    </li>
                  );
                })}
              </ol>
            )}
            {free.length > 0 && (
              <div className="flex flex-wrap items-center gap-1.5" data-free-series>
                <span className="text-muted-foreground text-xs">{t('rotation.add')}</span>
                {free.map((each) => (
                  <Chip key={each.id} onClick={() => set({ members: [...form.members, { seriesId: each.id, active: true }] })}>
                    + {each.name}
                  </Chip>
                ))}
              </div>
            )}
            {series && choices.length < 2 && <span className="text-warning text-xs">{t('rotation.tooFewSeries')}</span>}
            {problems.members && <span className="text-danger text-xs">{problems.members}</span>}
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            <Field label={id ? t('rotation.nextTurn') : t('rotation.startsWith')} problem={problems.startWith}>
              <select className={input} value={form.startWith} onChange={(event) => set({ startWith: event.target.value })}>
                <option value="">{id ? t('rotation.asItStands') : t('rotation.theFirst')}</option>
                {form.members
                  .filter((each) => each.active)
                  .map((each) => (
                    <option key={each.seriesId} value={each.seriesId}>
                      {nameOf(each.seriesId)}
                    </option>
                  ))}
              </select>
            </Field>
            <Field label={t('recurrence.break')} problem={problems.breakMinutes}>
              <input inputMode="numeric" className={input} value={form.breakMinutes} onChange={(event) => set({ breakMinutes: event.target.value })} />
            </Field>
          </div>
          {!started && (
            <div className="flex flex-col gap-2 text-sm">
              <span className="font-medium">{t('recurrence.firstStart')}</span>
              <Segments label={t('recurrence.firstStart')} options={firsts} value={form.first} onChange={(first) => set({ first, ...(first === 'after' && !form.firstAfter && { firstAfter: follows[0]?.id ?? '' }) })} small />
              {form.first === 'soon' && <span className="text-muted-foreground text-xs">{t('rotation.first.soonHint')}</span>}
              {form.first === 'at' && (
                <input
                  type="datetime-local"
                  aria-label={t('recurrence.firstStart')}
                  className={cn(input, 'max-w-64')}
                  value={form.firstStart}
                  onChange={(event) => set({ firstStart: event.target.value })}
                />
              )}
              {form.first === 'after' && (
                <select className={input} aria-label={t('rotation.first.after')} value={form.firstAfter} onChange={(event) => set({ firstAfter: event.target.value })}>
                  {followed && <option value={followed}>{t('rotation.first.stored')}</option>}
                  {follows.map((each) => (
                    <option key={each.id} value={each.id}>
                      {each.settings.name}
                    </option>
                  ))}
                </select>
              )}
              {(problems.firstStart ?? problems.firstAfter) && <span className="text-danger text-xs">{problems.firstStart ?? problems.firstAfter}</span>}
            </div>
          )}
          <div className="flex flex-col gap-2">
            <Switch checked={form.passOver} label={t('rotation.passOver')} onCheckedChange={(passOver) => set({ passOver })} />
            <span className="text-muted-foreground text-xs">{t('rotation.passOverHint')}</span>
          </div>
          <div className="grid gap-4 sm:grid-cols-2">
            {form.passOver && (
              <Field label={t('rotation.passOverMinutes')} problem={problems.passOverMinutes}>
                <input inputMode="numeric" className={input} value={form.passOverMinutes} onChange={(event) => set({ passOverMinutes: event.target.value })} />
              </Field>
            )}
            <Field label={t('recurrence.opensBefore')} problem={problems.opensBeforeMinutes} hint={t('rotation.opensBeforeHint')}>
              <input inputMode="numeric" className={input} value={form.opensBefore} onChange={(event) => set({ opensBefore: event.target.value })} />
            </Field>
          </div>
          {entered.length > 0 && (
            <p className="text-warning text-sm" data-entered>
              {t('rotation.playsFirst', { names: andList(entered) })}
            </p>
          )}
          <p className="text-muted-foreground text-xs">{t('rotation.openReplaced')}</p>
          <Problem text={submit.failure} />
          <div className="flex gap-2">
            <Button type="submit" disabled={submit.busy}>
              {id ? t('common.save') : t('rotation.create')}
            </Button>
            <Button type="button" variant="outline" onClick={() => navigate(back)}>
              {t('common.cancel')}
            </Button>
          </div>
        </CardContent>
      </Card>
    </form>
  );
}
