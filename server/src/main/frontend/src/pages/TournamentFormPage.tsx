import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { ordinal } from '@/lib/queue';
import { defaultTiebreaks, MAX_TIEBREAKS, TIEBREAKS } from '@/lib/tiebreaks';
import { Field, input, Redirect } from '@/components/Form';
import { FormatIcon } from '@/components/FormatIcon';
import { Link } from '@/components/Link';
import { RecurrenceFields } from '@/components/RecurrenceFields';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { Modal } from '@/components/ui/modal';
import { Chip, Segments } from '@/components/ui/segments';
import { Switch } from '@/components/ui/switch';
import { booksApi, RequestFailed, seriesApi, tournamentsApi, usePolled } from '@/lib/api';
import {
  clockText,
  durationLine,
  durationText,
  gameCount,
  entriesOf,
  positionKindOf,
  presetOf,
  SECTIONS,
  sectionOf,
  sectionProblems,
  shownFields,
  startsAtOf,
  summaryOf,
  swissDefaultText,
  type PositionKind,
  type SectionId,
  type StartMode,
} from '@/lib/formSections';
import { parallelChoices, parallelChoiceText, roundByRoundHint } from '@/lib/parallel';
import { guardLeaving, navigate } from '@/lib/router';
import {
  defaultRule,
  mayCreateSeries,
  recurrenceFormOf,
  ruleInWords,
  ruleOfRecurrence,
  templateOf as seriesTemplateOf,
  type RecurrenceForm,
} from '@/lib/series';
import { FORMATS, MAX_SWISS_ROUNDS } from '@/lib/schedule';
import { manages, useSession } from '@/lib/session';
import { applyTemplate, TEMPLATES, templateOf, type TemplateKey } from '@/lib/templates';
import { deleteQuestion } from '@/lib/tournamentState';
import {
  autoJoinFillable,
  choosableBooks,
  clockFormOf,
  clockOf,
  emptyForm,
  engineLack,
  engineLackLabel,
  formField,
  ENGINE_JOIN,
  formOf,
  MAX_CYCLES,
  MAX_GAMES,
  MAX_STAGES,
  oddsOf,
  preset,
  settingsOf,
  slotLacks,
  tablebasesOn,
  type StageForm,
  type TournamentForm,
} from '@/lib/tournamentForm';
import { timePerSide } from '@/lib/clock';
import type { BookView, ClientView, EngineJoin, SeriesRequest, Slot, TournamentSummary, TournamentView } from '@/lib/types';
import { isoToLocal } from '@/lib/update';
import { cn } from '@/lib/utils';

/** What the form makes or changes (F40). */
type Mode =
  | { kind: 'new' }
  | { kind: 'edit'; id: string }
  | { kind: 'clone'; from: string }
  /** A series' template and rule (F34). */
  | { kind: 'series'; id: string }
  /** A new series from a tournament: Make recurring (F34). */
  | { kind: 'recurring'; from: string };

/** All the form holds: the settings' fields, the start and the series' rule. */
interface State {
  form: TournamentForm;
  startMode: StartMode;
  /** The start time as a `datetime-local` value. */
  startsAt: string;
  recurrence: RecurrenceForm;
}

const newRecurrence = (): RecurrenceForm => recurrenceFormOf(defaultRule(), 60, 30, true);

const moment = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' });

/**
 * Creates a tournament, changes one, clones one, or creates or changes a series (F40): one page in eight sections, a
 * contents list on the left and a summary on the right that stays in view.
 */
export function TournamentFormPage({ mode }: { mode: Mode }) {
  const { site, account, loaded: sessionLoaded } = useSession();
  const serverPieces = site?.tablebasePieces ?? 0;
  const [state, setState] = useState<State>({ form: emptyForm, startMode: 'manual', startsAt: '', recurrence: newRecurrence() });
  const [initial, setInitial] = useState<string | null>(mode.kind === 'new' ? JSON.stringify(state) : null);
  const [view, setView] = useState<TournamentView | null>(null);
  const [serverProblems, setServerProblems] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [attempted, setAttempted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [picking, setPicking] = useState(false);
  // Make recurring on a running tournament: the first of a back-to-back series may follow it (F45)
  const [follow, setFollow] = useState<{ id: string; name: string } | null>(null);
  // bumped when a template or one of the user's tournaments replaces the form, so that sections with choices of their own start over
  const [replaced, setReplaced] = useState(0);
  const { data: clients } = usePolled(() => (account ? tournamentsApi.clients() : Promise.resolve([])), null, [account?.username]);
  const { data: books } = usePolled(() => (account ? booksApi.list() : Promise.resolve([])), null, [account?.username]);
  const form = state.form;

  useEffect(() => {
    if (mode.kind === 'new' || !sessionLoaded) {
      return;
    }
    const owner = account?.username ?? null;
    const loaded = (next: State) => {
      setState(next);
      setInitial(JSON.stringify(next));
    };
    const load = async () => {
      if (mode.kind === 'series') {
        const series = await seriesApi.get(mode.id);
        loaded({
          form: { ...formOf(series.settings), name: series.name },
          startMode: 'series',
          startsAt: '',
          recurrence: recurrenceFormOf(series.rule, series.opensBeforeMinutes, series.lateStartMinutes, series.waitForPrevious),
        });
        return;
      }
      const source = await tournamentsApi.get(mode.kind === 'edit' ? mode.id : mode.from);
      if (mode.kind === 'edit') {
        if (source.status !== 'registering') {
          navigate(`/tournaments/${encodeURIComponent(mode.id)}`, { force: true });
          return;
        }
        setView(source);
        const startsAt = source.settings.startsAt ?? null;
        loaded({ form: formOf(source.settings), startMode: startsAt ? 'at' : 'manual', startsAt: startsAt ? isoToLocal(startsAt) : '', recurrence: newRecurrence() });
      } else if (mode.kind === 'clone') {
        const cloned = formOf(source.settings, { owner });
        loaded({ form: { ...cloned, name: `${cloned.name} (copy)` }, startMode: 'manual', startsAt: '', recurrence: newRecurrence() });
      } else {
        const template = seriesTemplateOf(source.settings, owner, source.start?.seriesId != null);
        setFollow(source.status === 'running' ? { id: source.id, name: source.settings.name } : null);
        loaded({ form: formOf(template, { owner }), startMode: 'series', startsAt: '', recurrence: newRecurrence() });
      }
    };
    load().catch((error: Error) => setFailure(error.message));
    // a clone keeps only the signed-in user's engines, so it waits for the session
  }, [mode.kind, 'id' in mode ? mode.id : 'from' in mode ? mode.from : '', sessionLoaded, account?.username]);

  const dirty = initial != null && JSON.stringify(state) !== initial;
  const dirtyRef = useRef(dirty);
  dirtyRef.current = dirty;
  useEffect(() => {
    if (!dirty) {
      return;
    }
    const unload = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener('beforeunload', unload);
    const release = guardLeaving((_, leave) => {
      if (window.confirm('Leave without saving?')) {
        leave();
      }
    });
    return () => {
      window.removeEventListener('beforeunload', unload);
      release();
    };
  }, [dirty]);

  // a server problem stands until the form changes again
  const setForm = (update: (previous: TournamentForm) => TournamentForm) => {
    setServerProblems({});
    setState((previous) => ({ ...previous, form: update(previous.form) }));
  };
  const set = <K extends keyof TournamentForm>(key: K, value: TournamentForm[K]) => setForm((previous) => ({ ...previous, [key]: value }));
  const setStart = (change: Partial<State>) => {
    setServerProblems({});
    setState((previous) => ({ ...previous, ...change }));
  };

  // every check runs on every change (F40); the name and an empty start time wait for the first Create
  // in yolo mode there is no owner whose engines could be kept out (F41)
  const checked = settingsOf(account?.yolo ? { ...form, engineJoin: [...ENGINE_JOIN] } : form);
  const lacks = slotLacks(form, clients ?? []);
  const problems: Record<string, string> = { ...checked.problems };
  if (lacks.size > 0 && !problems.slots) {
    problems.slots = `${lacks.size === 1 ? 'an engine cannot' : `${lacks.size} engines cannot`} play with these settings; remove ${lacks.size === 1 ? 'it' : 'them'} or change the settings`;
  }
  const startsAt = state.startMode === 'at' ? startsAtOf(state.startsAt) : {};
  if (startsAt.problem && (attempted || state.startsAt !== '')) {
    problems.startsAt = startsAt.problem;
  }
  if (!attempted) {
    delete problems.name;
  }
  Object.assign(problems, serverProblems);
  const bySection = sectionProblems(problems);
  const seriesMode = mode.kind === 'series' || mode.kind === 'recurring';
  const seriesRule = state.startMode === 'series' ? ruleInWords(ruleOfRecurrence(state.recurrence), Number(state.recurrence.opensBefore)) : null;
  const lines = summaryOf(form, { books: books ?? [], serverPieces, startMode: state.startMode, startsAt: startsAt.iso ?? null, seriesRule, moment });

  const submit = async () => {
    setAttempted(true);
    setFailure(null);
    setServerProblems({});
    const blocking = { ...checked.problems, ...(lacks.size > 0 && { slots: 'x' }), ...(startsAt.problem && { startsAt: startsAt.problem }) };
    if (!checked.settings || Object.keys(blocking).length > 0) {
      const first = SECTIONS.find(({ id }) => Object.keys(blocking).some((field) => sectionOf(field) === id));
      document.getElementById(first ? `section-${first.id}` : 'tournament-name')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
      return;
    }
    setBusy(true);
    try {
      let target: string;
      if (state.startMode === 'series') {
        const request: SeriesRequest = {
          name: checked.settings.name,
          settings: { ...checked.settings, startsAt: null },
          rule: ruleOfRecurrence(state.recurrence),
          opensBeforeMinutes: Number(state.recurrence.opensBefore),
          lateStartMinutes: Number(state.recurrence.lateStart),
          waitForPrevious: state.recurrence.waitForPrevious,
        };
        const saved = mode.kind === 'series' ? await seriesApi.update(mode.id, request) : await seriesApi.create(request);
        target = `/series/${encodeURIComponent(saved.id)}`;
      } else {
        const settings = { ...checked.settings, startsAt: state.startMode === 'at' ? (startsAt.iso ?? null) : null };
        const saved = mode.kind === 'edit' ? await tournamentsApi.update(mode.id, settings) : await tournamentsApi.create(settings);
        // a change without a start time keeps the stored one (F34), so clearing it is its own request
        if (mode.kind === 'edit' && state.startMode === 'manual' && view?.settings.startsAt) {
          await tournamentsApi.clearStartsAt(mode.id);
        }
        target = `/tournaments/${encodeURIComponent(saved.id)}`;
      }
      setInitial(JSON.stringify(state));
      navigate(target, { force: true });
    } catch (error) {
      const field = error instanceof RequestFailed ? error.failure.field : null;
      const mapped = field?.startsWith('rule.') || field === 'opensBeforeMinutes' || field === 'lateStartMinutes' ? field : formField(field);
      if (error instanceof RequestFailed && mapped && (mapped === 'name' || sectionOf(mapped) != null)) {
        setServerProblems({ [mapped]: error.failure.reason });
      } else {
        setFailure((error as Error).message);
      }
    } finally {
      setBusy(false);
    }
  };

  const remove = async () => {
    if (mode.kind !== 'edit' || !view) {
      return;
    }
    const question = deleteQuestion(view, manages(account, view.owner), account?.admin ?? false);
    if (!question || !window.confirm(question)) {
      return;
    }
    try {
      await tournamentsApi.remove(mode.id);
      navigate('/tournaments', { force: true });
    } catch (error) {
      setFailure((error as Error).message);
    }
  };

  if (sessionLoaded && !account) {
    return <Redirect to={`/sign-in?next=${encodeURIComponent(window.location.pathname)}`} />;
  }
  if (initial == null) {
    return <p className="text-muted-foreground p-4 text-sm">{failure ?? 'Loading…'}</p>;
  }

  const title = {
    new: 'New tournament',
    edit: 'Change the tournament',
    clone: 'Clone the tournament',
    series: 'Change the series',
    recurring: 'Make recurring',
  }[mode.kind];
  const back =
    mode.kind === 'new' ? '/tournaments' : mode.kind === 'series' ? `/series/${encodeURIComponent(mode.id)}` : `/tournaments/${encodeURIComponent('id' in mode ? mode.id : mode.from)}`;
  const deletable = mode.kind === 'edit' && view != null && deleteQuestion(view, manages(account, view.owner), account?.admin ?? false) != null;
  const templates = mode.kind === 'new' || mode.kind === 'clone';
  const startModes: { value: StartMode; label: string }[] = seriesMode
    ? [{ value: 'series', label: 'Repeat as a series' }]
    : [
        { value: 'manual', label: 'When I press Start' },
        { value: 'at', label: 'At a time' },
        ...(mode.kind !== 'edit' && mayCreateSeries(account, site) ? [{ value: 'series' as const, label: 'Repeat as a series' }] : []),
      ];

  const summary = (
    <Summary
      form={form}
      lines={lines}
      bySection={bySection}
      lacks={lacks}
      failure={failure}
      nameProblem={problems.name}
      warnings={[
        entriesOf(form).entrants < 2 ? 'Fewer than 2 entries so far: a tournament starts with at least 2.' : null,
        form.rated && Object.keys(oddsOf(form, {})).length > 0 ? 'Rated, but an entry has time odds: odds games are not rated.' : null,
        state.startMode === 'at' && startsAt.iso ? `Starts by itself in ${durationText(Date.parse(startsAt.iso) - Date.now())}; entries stay open until then.` : null,
      ]}
    />
  );
  const submitLabel = mode.kind === 'edit' || mode.kind === 'series' ? 'Save' : state.startMode === 'series' ? 'Create series' : 'Create';
  const others = (
    <>
      <Button type="button" variant="outline" onClick={() => navigate(back)}>
        Cancel
      </Button>
      {deletable && (
        <Button type="button" variant="outline" className="text-danger" onClick={() => void remove()} data-delete>
          Delete tournament
        </Button>
      )}
    </>
  );
  const actions = (
    <div className="flex flex-col gap-2">
      <Button type="button" disabled={busy} onClick={() => void submit()} data-submit>
        {submitLabel}
      </Button>
      {others}
    </div>
  );

  return (
    <div className="grid gap-4 pb-20 sm:pb-0 lg:grid-cols-[13rem_minmax(0,46rem)_17rem] lg:justify-center">
      <Contents back={back} lines={lines} bySection={bySection} />
      <div className="flex min-w-0 flex-col gap-3">
        <Link href={back} className="text-muted-foreground text-xs hover:underline lg:hidden">
          {back === '/tournaments' ? '← Tournaments' : '← Back'}
        </Link>
        <div id="tournament-name" className="flex flex-col gap-1">
          <div className="flex flex-wrap items-center gap-2">
            <label htmlFor="tournament-name-input" className="text-lg font-semibold">
              {title}
            </label>
            {view && (
              <span className="text-muted-foreground text-xs" data-form-status>
                {view.queue?.position ? `Queued (${ordinal(view.queue.position)})` : 'Registering'} · {view.entries.length} {view.entries.length === 1 ? 'entry' : 'entries'} in
              </span>
            )}
          </div>
          <input
            id="tournament-name-input"
            className={cn(input, 'h-9 text-base')}
            value={form.name}
            maxLength={80}
            placeholder={state.startMode === 'series' ? 'Name of the series, such as Daily Blitz' : 'Name'}
            onChange={(e) => set('name', e.target.value)}
          />
          {problems.name && <span className="text-xs text-danger">{problems.name}</span>}
          {state.startMode === 'series' && (
            <span className="text-muted-foreground text-xs">
              Each tournament is named after it with its date, such as “Daily Blitz 2026-12-15”.{' '}
              {mode.kind === 'series'
                ? 'Changes apply to tournaments that have not opened yet.'
                : 'Each tournament of the series gets these settings, its engines and its open slots.'}
            </span>
          )}
        </div>
        {templates && (
          <div className="flex flex-wrap items-center gap-1.5" data-templates>
            <span className="mr-1 text-sm font-medium">Start from</span>
            {TEMPLATES.map((template) => (
              <Chip
                key={template.key}
                active={templateOf(form, serverPieces) === template.key}
                onClick={() => {
                  setReplaced((count) => count + 1);
                  setForm((previous) => applyTemplate(previous, template.key as TemplateKey, serverPieces));
                }}
              >
                {template.name}
              </Chip>
            ))}
            <Chip onClick={() => setPicking(true)}>From one of mine…</Chip>
          </div>
        )}
        <div className="lg:hidden max-sm:hidden">
          <Card>
            <CardContent className="flex flex-col gap-3 py-3">
              {summary}
              {actions}
            </CardContent>
          </Card>
        </div>
        <Section id="format" line={lines.format} problem={bySection.format}>
          <FormatSection form={form} problems={problems} set={set} setForm={setForm} />
        </Section>
        <Section id="entries" line={lines.entries} problem={bySection.entries}>
          <Entries form={form} clients={clients ?? []} problems={problems} set={set} yolo={account?.yolo ?? false} />
        </Section>
        <Section id="clock" line={lines.clock} problem={bySection.clock}>
          <Clock form={form} problems={problems} setForm={setForm} />
        </Section>
        <Section id="openings" line={lines.openings} problem={bySection.openings}>
          <Openings key={replaced} form={form} books={books ?? []} problems={problems} set={set} setForm={setForm} />
        </Section>
        <Section id="engines" line={lines.engines} problem={bySection.engines}>
          <Engines form={form} problems={problems} set={set} />
        </Section>
        <Section id="adjudication" line={lines.adjudication} problem={bySection.adjudication}>
          <Adjudication key={replaced} form={form} problems={problems} set={set} setForm={setForm} serverPieces={serverPieces} />
        </Section>
        <Section id="standings" line={lines.standings} problem={bySection.standings}>
          <div className="flex flex-col gap-3">
            <Tiebreaks form={form} set={set} />
            <div className="flex flex-col gap-1">
              <Switch checked={form.rated} onCheckedChange={(on) => set('rated', on)} label="Rated" />
              <span className="text-muted-foreground text-xs">Its games count for the rankings of setups and users.</span>
            </div>
          </div>
        </Section>
        <Section id="start" line={lines.start} problem={bySection.start}>
          <div className="flex flex-col gap-3">
            {startModes.length > 1 && (
              <Segments label="Start" options={startModes} value={state.startMode} onChange={(startMode) => setStart({ startMode })} small />
            )}
            {state.startMode === 'at' && (
              <Field
                label="Date and time"
                problem={problems.startsAt}
                hint={`${Intl.DateTimeFormat().resolvedOptions().timeZone}${startsAt.iso ? ` · in ${durationText(Date.parse(startsAt.iso) - Date.now())}` : ''}; the server starts it then, as if you pressed Start.`}
              >
                <input type="datetime-local" className={cn(input, 'max-w-64')} value={state.startsAt} onChange={(e) => setStart({ startsAt: e.target.value })} data-starts-at />
              </Field>
            )}
            {state.startMode === 'series' && (
              <RecurrenceFields
                form={state.recurrence}
                onChange={(recurrence) => setStart({ recurrence })}
                problems={problems}
                admin={account?.admin ?? false}
                follow={follow}
              />
            )}
            {state.startMode !== 'series' && !account?.admin && (
              <p className="text-muted-foreground text-xs">If you already run a tournament, this one waits in your queue and starts when that one ends.</p>
            )}
            <div className="grid gap-3 sm:grid-cols-2">
              <Field label="Who may watch" hint="The tournament, its games and their streams">
                <select className={input} value={form.visibility} onChange={(e) => set('visibility', e.target.value as TournamentForm['visibility'])}>
                  <option value="public">Everyone</option>
                  <option value="users">Signed-in users</option>
                  <option value="participants">Participants only</option>
                </select>
              </Field>
              <Field label="Wait for followers" problem={problems.followWaitSeconds} hint="How long a game waits before its first move for the spectators following into it">
                <select className={input} value={form.followWaitSeconds} onChange={(e) => set('followWaitSeconds', Number(e.target.value))}>
                  <option value={0}>Off</option>
                  {[10, 15, 20, 25, 30].map((seconds) => (
                    <option key={seconds} value={seconds}>
                      {seconds} s
                    </option>
                  ))}
                </select>
              </Field>
            </div>
          </div>
        </Section>
      </div>
      <aside className="hidden lg:block">
        <Card className="sticky top-3">
          <CardContent className="flex flex-col gap-3 py-3">
            {summary}
            {actions}
          </CardContent>
        </Card>
      </aside>
      <PhoneBar
        form={form}
        errors={Object.keys(bySection).length + (problems.name ? 1 : 0) + (failure ? 1 : 0)}
        busy={busy}
        label={submitLabel}
        onSubmit={() => void submit()}
        summary={summary}
        others={others}
      />
      {picking && account && (
        <PickOwn
          owner={account.username}
          onCancel={() => setPicking(false)}
          onPick={(picked) => {
            setPicking(false);
            setReplaced((count) => count + 1);
            const cloned = formOf(picked.settings, { owner: account.username });
            setForm((previous) => ({ ...cloned, name: previous.name.trim() !== '' ? previous.name : `${cloned.name} (copy)` }));
          }}
        />
      )}
    </div>
  );
}

/** The contents list (F40): each section with its line, or its first problem in red; the section in view stands out. */
function Contents({ back, lines, bySection }: { back: string; lines: Record<SectionId, string>; bySection: Partial<Record<SectionId, string>> }) {
  const [inView, setInView] = useState<SectionId>('format');
  useEffect(() => {
    const observer = new IntersectionObserver(
      (seen) => {
        const top = seen.filter((each) => each.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)[0];
        if (top) {
          setInView(top.target.id.replace('section-', '') as SectionId);
        }
      },
      { rootMargin: '0px 0px -60% 0px' },
    );
    SECTIONS.forEach(({ id }) => {
      const element = document.getElementById(`section-${id}`);
      if (element) {
        observer.observe(element);
      }
    });
    return () => observer.disconnect();
  }, []);
  return (
    <aside className="hidden lg:block">
      <nav className="sticky top-3 flex flex-col gap-0.5 text-sm" aria-label="Sections" data-contents>
        <Link href={back} className="text-muted-foreground mb-1 text-xs hover:underline">
          {back === '/tournaments' ? '← Tournaments' : '← Back'}
        </Link>
        {SECTIONS.map(({ id, title }) => (
          <a
            key={id}
            href={`#section-${id}`}
            onClick={(event) => {
              event.preventDefault();
              document.getElementById(`section-${id}`)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
            }}
            className={cn('flex flex-col rounded-md px-2 py-1 hover:bg-muted', inView === id && 'bg-muted')}
          >
            <span className={inView === id ? 'font-medium' : ''}>{title}</span>
            <span className={cn('truncate text-xs', bySection[id] ? 'text-danger' : 'text-muted-foreground')}>{bySection[id] ?? lines[id]}</span>
          </a>
        ))}
      </nav>
    </aside>
  );
}

/** A section card: its title, its line in words (or its first problem), and its fields. */
function Section({ id, line, problem, children }: { id: SectionId; line: string; problem?: string; children: ReactNode }) {
  const title = SECTIONS.find((section) => section.id === id)!.title;
  return (
    <Card id={`section-${id}`} className="scroll-mt-3" data-section={id}>
      <CardHeader className="flex-wrap">
        <h2 className="font-semibold">{title}</h2>
        <span className={cn('min-w-0 truncate text-xs', problem ? 'text-danger' : 'text-muted-foreground')} data-section-line>
          {problem ?? line}
        </span>
      </CardHeader>
      <CardContent className="py-3">{children}</CardContent>
    </Card>
  );
}

/** The summary (F40): games, duration, every section's line, problems and warnings. */
function Summary({
  form,
  lines,
  bySection,
  lacks,
  failure,
  nameProblem,
  warnings,
}: {
  form: TournamentForm;
  lines: Record<SectionId, string>;
  bySection: Partial<Record<SectionId, string>>;
  lacks: Map<string, string>;
  failure: string | null;
  nameProblem?: string;
  warnings: (string | null)[];
}) {
  const games = gameCount(form);
  const { entrants } = entriesOf(form);
  const duration = durationLine(form);
  const errors = [
    ...(nameProblem ? [`Name: ${nameProblem}`] : []),
    ...SECTIONS.filter(({ id }) => bySection[id] && !(id === 'entries' && lacks.size > 0)).map(({ id, title }) => `${title}: ${bySection[id]}`),
    ...[...lacks].map(([engine, lack]) => `${engine.split('/').slice(-1)[0]}: ${lack}`),
    ...(games > MAX_GAMES ? [`More than the ${MAX_GAMES} games a tournament may have.`] : []),
    ...(failure ? [failure] : []),
  ];
  return (
    <div className="flex flex-col gap-3 text-sm" data-summary>
      <div>
        <div className={cn('text-2xl font-semibold', games > MAX_GAMES && 'text-danger')} data-game-count>
          {games} game{games === 1 ? '' : 's'}
        </div>
        <div className="text-muted-foreground text-xs">
          {entrants} {entrants === 1 ? 'entry' : 'entries'}
          {duration ? ` · ${duration}` : ''}
        </div>
      </div>
      <dl className="grid grid-cols-[5.5rem_1fr] gap-x-2 gap-y-1 text-xs">
        {SECTIONS.map(({ id, title }) => (
          <div key={id} className="contents">
            <dt className="text-muted-foreground">{title.replace(' and hardware', '').replace(' and audience', '')}</dt>
            <dd className="min-w-0 break-words">{lines[id]}</dd>
          </div>
        ))}
      </dl>
      {errors.map((error) => (
        <p key={error} className="rounded-md bg-danger/10 px-2 py-1.5 text-xs text-danger" data-summary-error>
          {error}
        </p>
      ))}
      {warnings
        .filter((warning): warning is string => warning != null)
        .map((warning) => (
          <p key={warning} className="rounded-md bg-warning/10 px-2 py-1.5 text-xs text-warning" data-summary-warning>
            {warning}
          </p>
        ))}
    </div>
  );
}

/** On a phone (F40): a bar at the bottom with the game count, the number of problems and Create; the count opens the summary. */
function PhoneBar({
  form,
  errors,
  busy,
  label,
  onSubmit,
  summary,
  others,
}: {
  form: TournamentForm;
  errors: number;
  busy: boolean;
  label: string;
  onSubmit: () => void;
  summary: ReactNode;
  others: ReactNode;
}) {
  const [open, setOpen] = useState(false);
  const games = gameCount(form);
  return (
    <div className="fixed inset-x-0 bottom-0 z-10 border-t border-border bg-card sm:hidden" data-phone-bar>
      {open && (
        <div className="flex max-h-[60vh] flex-col gap-3 overflow-y-auto border-b border-border p-3">
          {summary}
          <div className="flex flex-col gap-2">{others}</div>
        </div>
      )}
      <div className="flex items-center gap-3 px-3 py-2">
        <button type="button" className="flex flex-col items-start text-left" onClick={() => setOpen(!open)} aria-expanded={open}>
          <span className="font-semibold">
            {games} game{games === 1 ? '' : 's'} {open ? '▾' : '▴'}
          </span>
          {errors > 0 && <span className="text-xs text-danger">{errors === 1 ? '1 problem' : `${errors} problems`}</span>}
        </button>
        <Button type="button" className="ml-auto" disabled={busy} onClick={onSubmit} data-submit>
          {label}
        </Button>
      </div>
    </div>
  );
}

/** "From one of mine…" (F40): the user's own tournaments, newest first. */
function PickOwn({ owner, onCancel, onPick }: { owner: string; onCancel: () => void; onPick: (picked: TournamentSummary) => void }) {
  const [own, setOwn] = useState<TournamentSummary[] | null>(null);
  useEffect(() => {
    tournamentsApi
      .list()
      .then((all) => setOwn(all.filter((each) => each.owner === owner).sort((a, b) => b.createdAt.localeCompare(a.createdAt))))
      .catch(() => setOwn([]));
  }, [owner]);
  return (
    <Modal label="Start from one of your tournaments" onCancel={onCancel} wide>
      <h2 className="font-semibold">Start from one of yours</h2>
      <div className="flex max-h-80 flex-col divide-y divide-border overflow-y-auto rounded-md border border-border" data-own-tournaments>
        {own == null && <p className="text-muted-foreground px-2 py-1.5 text-xs">Loading…</p>}
        {own?.length === 0 && <p className="text-muted-foreground px-2 py-1.5 text-xs">You have no tournament yet.</p>}
        {own?.map((each) => (
          <button key={each.id} type="button" className="flex flex-col px-2 py-1.5 text-left hover:bg-muted" onClick={() => onPick(each)}>
            <span className="font-medium">{each.settings.name}</span>
            <span className="text-muted-foreground text-xs">
              {each.status} · {FORMATS[each.settings.format] ?? FORMATS['round-robin']} · {clockText(clockFormOf(each.settings))}
            </span>
          </button>
        ))}
      </div>
      <div className="flex justify-end">
        <Button type="button" variant="outline" onClick={onCancel}>
          Cancel
        </Button>
      </div>
    </Modal>
  );
}

type Setter = <K extends keyof TournamentForm>(key: K, value: TournamentForm[K]) => void;
type FormUpdate = (update: (previous: TournamentForm) => TournamentForm) => void;

const FORMAT_CARDS = [
  { value: 'round-robin', name: 'Round robin', text: 'Everyone plays everyone' },
  { value: 'gauntlet', name: 'Gauntlet', text: 'Challengers play the field' },
  { value: 'swiss', name: 'Swiss', text: 'Paired by score, round by round' },
] as const;

function FormatSection({ form, problems, set, setForm }: { form: TournamentForm; problems: Record<string, string>; set: Setter; setForm: FormUpdate }) {
  return (
    <div className="flex flex-col gap-4">
      <div role="radiogroup" aria-label="Format" className="grid grid-cols-3 gap-2">
        {FORMAT_CARDS.map((card) => {
          const chosen = form.format === card.value;
          return (
            <button
              key={card.value}
              type="button"
              role="radio"
              aria-checked={chosen}
              onClick={() =>
                // once, when Gauntlet is chosen: game pairs, each position with both colours (F17)
                setForm((previous) => ({
                  ...previous,
                  format: card.value,
                  gamesPerEncounter: card.value === 'gauntlet' && previous.format !== 'gauntlet' ? 2 : previous.gamesPerEncounter,
                }))
              }
              className={cn(
                'flex flex-col items-center gap-1 rounded-md border p-2 text-center transition-colors focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-2',
                chosen ? 'border-primary bg-primary/10 ring-1 ring-primary' : 'border-border hover:bg-muted',
              )}
              data-format={card.value}
            >
              <FormatIcon format={card.value} className={cn('h-8 w-10', chosen ? 'text-primary' : 'text-muted-foreground')} />
              <span className="text-sm font-medium">{card.name}</span>
              <span className="text-muted-foreground text-xs">{card.text}</span>
            </button>
          );
        })}
      </div>
      <div className="grid gap-3 sm:grid-cols-3">
        <Field
          label="Games per encounter"
          problem={problems.gamesPerEncounter}
          hint={form.variant === 'chess960' || form.source === 'book' ? '2 play every position with both colours.' : 'With 2, the second game swaps the colours from the same position.'}
        >
          <select className={input} value={form.gamesPerEncounter} onChange={(e) => set('gamesPerEncounter', Number(e.target.value))}>
            <option value={1}>1</option>
            <option value={2}>2, colours swapped</option>
          </select>
        </Field>
        {form.format === 'swiss' ? (
          <Field
            label="Rounds"
            problem={problems.swissRounds}
            hint={`Empty for ${swissDefaultText(form)}; at most one fewer than the entries. A Swiss plays round by round, one cycle.`}
          >
            <input
              className={input}
              type="number"
              min={1}
              max={MAX_SWISS_ROUNDS}
              placeholder="default"
              value={form.swissRounds}
              onChange={(e) => set('swissRounds', e.target.value)}
            />
          </Field>
        ) : (
          <>
            <Field label="Cycles" problem={problems.cycles} hint="How often the whole schedule is played; every second cycle swaps the colours">
              <input className={input} type="number" min={1} max={MAX_CYCLES} value={form.cycles} onChange={(e) => set('cycles', e.target.value)} />
            </Field>
            <Field
              label="Rounds"
              hint={
                form.roundMode === 'round-by-round'
                  ? 'Round by round: a round starts when every game of the round before has ended.'
                  : 'Available opponents: a game starts as soon as both engines are free.'
              }
            >
              <select className={input} value={form.roundMode} onChange={(e) => set('roundMode', e.target.value as TournamentForm['roundMode'])}>
                <option value="round-by-round">Round by round</option>
                <option value="available-opponents">Available opponents</option>
              </select>
            </Field>
          </>
        )}
      </div>
      <Field label="Variant" hint={form.variant === 'chess960' ? 'The back rank in one of 960 arrangements; engines need UCI_Chess960.' : undefined}>
        <Segments
          label="Variant"
          small
          options={[
            { value: 'standard', label: 'Standard' },
            { value: 'chess960', label: 'Chess960' },
          ]}
          value={form.variant}
          onChange={(variant) =>
            // once, when Chess960 is chosen: game pairs play every position with both colours; a book is of one variant (F19)
            setForm((previous) => ({
              ...previous,
              variant,
              gamesPerEncounter: variant === 'chess960' && previous.variant !== 'chess960' ? 2 : previous.gamesPerEncounter,
              book: variant === previous.variant ? previous.book : '',
              startFens: variant === previous.variant ? previous.startFens : '',
            }))
          }
        />
      </Field>
    </div>
  );
}

function Entries({ form, clients, problems, set, yolo }: { form: TournamentForm; clients: ClientView[]; problems: Record<string, string>; set: Setter; yolo: boolean }) {
  const fillable = autoJoinFillable(form);
  // whose engines auto-join adds binds only auto-join: engines entered by hand always play (F41)
  const choosing = fillable && form.autoJoin;
  return (
    <div className="flex flex-col gap-3">
      <Slots
        form={form}
        clients={clients}
        problem={problems.slots}
        problems={problems}
        onChange={(slots) => set('slots', slots)}
        onOdds={(entrant, percent) => set('timeOdds', { ...form.timeOdds, [entrant]: percent })}
      />
      <div className="grid gap-3 sm:grid-cols-2">
        <Field
          label="Open slots"
          problem={problems.openSlots}
          hint={
            form.format === 'gauntlet'
              ? 'Any signed-in user may fill one, with one engine, in the field; 0 keeps the tournament private for players.'
              : 'Any signed-in user may fill one, with one engine; 0 keeps the tournament private for players.'
          }
        >
          <input className={input} type="number" min={0} max={64} value={form.openSlots} onChange={(e) => set('openSlots', e.target.value)} />
        </Field>
        <div className="flex flex-col justify-center gap-1">
          <span className={cn(!fillable && 'opacity-50')} data-auto-join>
            <Switch checked={form.autoJoin} onCheckedChange={(on) => fillable && set('autoJoin', on)} label="Fill free slots with auto-join engines" />
          </span>
          <span className="text-muted-foreground text-xs">
            {fillable
              ? "Engines whose owners let them join matching tournaments by themselves take the open slots still free, and invited users' empty slots, when you start."
              : 'No open or invited slots.'}
          </span>
        </div>
      </div>
      {!yolo && (
        <Field label="Auto-join adds engines of" problem={problems.engineJoin} hint={ENGINE_JOIN_HINT}>
          <div className={cn('flex flex-wrap gap-x-4 gap-y-1 text-sm', !choosing && 'opacity-50')} data-engine-join>
            {ENGINE_JOIN.map((choice) => (
              <label key={choice} className="flex items-center gap-1.5">
                <input
                  type="checkbox"
                  checked={form.engineJoin.includes(choice)}
                  disabled={!choosing}
                  onChange={(e) =>
                    set('engineJoin', e.target.checked ? ENGINE_JOIN.filter((each) => each === choice || form.engineJoin.includes(each)) : form.engineJoin.filter((each) => each !== choice))
                  }
                />
                {ENGINE_JOIN_LABELS[choice]}
              </label>
            ))}
          </div>
        </Field>
      )}
      {form.format === 'swiss' && (
        <Field label="Seeding" hint={SEEDING_HINTS[form.seeding]}>
          <Segments
            label="Seeding"
            small
            options={[
              { value: 'ranking', label: 'By ranking' },
              { value: 'random', label: 'Random' },
              { value: 'slots', label: 'Slot order' },
            ]}
            value={form.seeding}
            onChange={(seeding) => set('seeding', seeding)}
          />
        </Field>
      )}
    </div>
  );
}

/** The three checkboxes of whose engines auto-join adds (F41). */
const ENGINE_JOIN_LABELS: Record<EngineJoin, string> = {
  'same-client': 'Same client',
  'other-clients': 'My other clients',
  'other-users': 'Other users',
};

const ENGINE_JOIN_HINT =
  'Only for auto-join at the start. Same client: more of your engines from a client that already has one in. My other clients: your engines from further clients. Other users: their engines. Engines you add yourself always play.';

/** What each seeding does (F36). */
const SEEDING_HINTS = {
  ranking: "By the engines' ratings in the rankings of the variant, highest first; unrated ones follow at random.",
  random: 'One random order, drawn at the start.',
  slots: 'The order of the slots above; open slots and auto-joined engines follow in the order they joined.',
} as const;

/** The slots: the owner's own engines and invited users, each one entry; open slots are only a number. */
function Slots({
  form,
  clients,
  problem,
  problems,
  onChange,
  onOdds,
}: {
  form: TournamentForm;
  clients: ClientView[];
  problem?: string;
  problems: Record<string, string>;
  onChange: (slots: Slot[]) => void;
  /** Sets an engine slot's time odds in percent, as typed (F35). */
  onOdds: (entrant: string, percent: string) => void;
}) {
  const [user, setUser] = useState('');
  const [suggestions, setSuggestions] = useState<string[]>([]);
  useEffect(() => {
    const prefix = user.trim();
    if (prefix.length === 0) {
      setSuggestions([]);
      return;
    }
    let active = true;
    const timer = window.setTimeout(() => {
      tournamentsApi
        .users(prefix)
        .then((found) => active && setSuggestions(found))
        .catch(() => active && setSuggestions([]));
    }, 150);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [user]);
  const slots = form.slots;
  const engines = clients.flatMap((client) =>
    client.engines.map((engine) => ({
      client: client.name,
      engine: engine.name,
      shown: engine.displayName ?? engine.idName ?? engine.name,
      lack: engineLack(engine, form),
      lackLabel: engineLackLabel(engine, form),
    })),
  );
  // an engine slot by the name its engine is shown under, while its client is connected (F23)
  const slotName = (client: string, engine: string) => engines.find((each) => each.client === client && each.engine === engine)?.shown ?? engine;
  const lacks = slotLacks(form, clients);
  const free = engines.filter((candidate) => !slots.some((slot) => slot.engine?.client === candidate.client && slot.engine.engine === candidate.engine));
  const addUser = () => {
    const name = user.trim().toLowerCase();
    if (name) {
      onChange([...slots, { user: name }]);
      setUser('');
    }
  };
  return (
    <div className="flex flex-col gap-2 text-sm">
      <p className="text-muted-foreground text-xs">
        Each slot is one entry: one of your engines, entered at once, or a user who fills it with one of theirs. Empty slots are
        dropped at the start.
      </p>
      <div className="divide-y divide-border rounded-md border border-border" data-slots>
        {slots.length === 0 && <p className="text-muted-foreground px-2 py-1.5 text-xs">No slot yet: add one of your engines or invite a user.</p>}
        {slots.map((slot, index) => {
          const entrant = slot.engine ? `${slot.engine.client}/${slot.engine.engine}` : null;
          const lack = entrant ? lacks.get(entrant) : undefined;
          return (
            <div key={slot.id ?? `new-${index}`} className="flex items-center gap-2 px-2 py-1.5">
              <span className="text-muted-foreground w-5 text-xs">{index + 1}</span>
              <span className="text-muted-foreground w-12 text-xs">{slot.engine ? 'engine' : 'user'}</span>
              <span className="flex min-w-0 flex-1 flex-col">
                <span className="truncate font-medium">{slot.engine ? slotName(slot.engine.client, slot.engine.engine) : slot.user}</span>
                {lack ? (
                  <span className="text-xs text-danger">{lack}</span>
                ) : (
                  <span className="text-muted-foreground truncate text-xs">{slot.engine ? slot.engine.client : 'invited, picks an engine'}</span>
                )}
              </span>
              {form.format === 'gauntlet' && (
                <label className="flex items-center gap-1.5 text-xs" title="A challenger plays every engine of the field">
                  <input
                    type="checkbox"
                    checked={slot.challenger === true}
                    onChange={(e) => onChange(slots.map((other, at) => (at === index ? { ...other, challenger: e.target.checked || undefined } : other)))}
                  />
                  Challenger
                </label>
              )}
              {entrant && (
                <label className="flex items-center gap-1 text-xs" title="Time odds (F35): this entry's clock in percent of the tournament's, 25 to 400; 100 for none" data-odds>
                  <span className="text-muted-foreground">Time</span>
                  <input
                    className={cn(input, 'h-7 w-16 px-1.5 text-right', problems[`odds.${entrant}`] && 'border-danger')}
                    inputMode="numeric"
                    placeholder="100"
                    aria-label={`Time odds of ${entrant} in %`}
                    value={form.timeOdds[entrant] ?? ''}
                    onChange={(e) => onOdds(entrant, e.target.value)}
                  />
                  %
                </label>
              )}
              <Button
                type="button"
                variant="ghost"
                className="h-7 px-2"
                aria-label="Remove"
                onClick={() => {
                  if (entrant) {
                    onOdds(entrant, '');
                  }
                  onChange(slots.filter((_, other) => other !== index));
                }}
              >
                ×
              </Button>
            </div>
          );
        })}
      </div>
      {problem && <span className="text-xs text-danger">{problem}</span>}
      <div className="grid gap-2 sm:grid-cols-2">
        <select
          className={input}
          value=""
          disabled={free.length === 0}
          onChange={(e) => {
            const picked = free[Number(e.target.value)];
            if (picked) {
              onChange([...slots, { engine: { client: picked.client, engine: picked.engine } }]);
            }
          }}
        >
          <option value="">{free.length === 0 ? 'No connected engine of yours left' : 'Add one of my engines…'}</option>
          {free.map((candidate, index) => (
            <option key={`${candidate.client}/${candidate.engine}`} value={index} disabled={candidate.lack != null} title={candidate.lack ?? undefined}>
              {candidate.shown} ({candidate.client})
              {candidate.lackLabel ? ` (${candidate.lackLabel})` : ''}
            </option>
          ))}
        </select>
        <div className="flex gap-2">
          <input
            className={input}
            list="bestnode-usernames"
            placeholder="Invite a user…"
            value={user}
            onChange={(e) => setUser(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') {
                e.preventDefault();
                addUser();
              }
            }}
          />
          <datalist id="bestnode-usernames">
            {suggestions.map((name) => (
              <option key={name} value={name} />
            ))}
          </datalist>
          <Button type="button" variant="outline" onClick={addUser} disabled={!user.trim()}>
            Invite
          </Button>
        </div>
      </div>
    </div>
  );
}

/** Quick picks for the clock (F40, F35): base + increment, moves per period, TCEC's two stages. */
const CLOCK_PICKS: { label: string; clock: Pick<TournamentForm, 'clockType' | 'seconds' | 'incrementMs' | 'firstMoves' | 'stages'> }[] = [
  { label: '1+0.1', clock: { clockType: 'clock', seconds: '60', incrementMs: '100', firstMoves: '', stages: [] } },
  { label: '3+2', clock: { clockType: 'clock', seconds: '180', incrementMs: '2000', firstMoves: '', stages: [] } },
  { label: '10+5', clock: { clockType: 'clock', seconds: '600', incrementMs: '5000', firstMoves: '', stages: [] } },
  { label: '40/5′', clock: { clockType: 'clock', seconds: '300', incrementMs: '0', firstMoves: '40', stages: [] } },
  {
    label: 'TCEC 120′/40 + 60′+15″',
    clock: { clockType: 'clock', seconds: '7200', incrementMs: '0', firstMoves: '40', stages: [{ moves: '', seconds: '3600', incrementMs: '15000' }] },
  },
];

const samePick = (form: TournamentForm, clock: (typeof CLOCK_PICKS)[number]['clock']) =>
  form.clockType === clock.clockType &&
  Number(form.seconds) === Number(clock.seconds) &&
  Number(form.incrementMs) === Number(clock.incrementMs) &&
  form.firstMoves.trim() === clock.firstMoves &&
  JSON.stringify(form.stages) === JSON.stringify(clock.stages);

function Clock({ form, problems, setForm }: { form: TournamentForm; problems: Record<string, string>; setForm: FormUpdate }) {
  const perMove = form.clockType === 'movetime';
  const checked: Record<string, string> = {};
  const { timeControl, initialMs, incrementMs } = clockOf(form, checked);
  const perSide = Object.keys(checked).length === 0 ? timePerSide(timeControl ?? { initialMs, incrementMs }, 60) : null;
  const setStage = (index: number, field: keyof StageForm, value: string) =>
    setForm((previous) => ({ ...previous, stages: previous.stages.map((stage, at) => (at === index ? { ...stage, [field]: value } : stage)) }));
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center gap-1.5">
        <Chip active={!perMove} onClick={() => setForm((previous) => ({ ...previous, clockType: 'clock' }))}>
          Clock
        </Chip>
        <Chip active={perMove} onClick={() => setForm((previous) => ({ ...previous, clockType: 'movetime', incrementMs: '0', firstMoves: '', stages: [] }))}>
          Time per move
        </Chip>
        <span className="bg-border mx-1 h-5 w-px" />
        {CLOCK_PICKS.map((pick) => (
          <Chip key={pick.label} active={samePick(form, pick.clock)} onClick={() => setForm((previous) => ({ ...previous, ...pick.clock }))}>
            {pick.label}
          </Chip>
        ))}
      </div>
      {perMove ? (
        <div className="grid gap-3 sm:grid-cols-2">
          <Field label="Time per move (s)" problem={problems.seconds} hint="Each move has this time; unused time is lost (UCI movetime).">
            <input className={input} inputMode="decimal" value={form.seconds} onChange={(e) => setForm((previous) => ({ ...previous, seconds: e.target.value }))} />
          </Field>
        </div>
      ) : (
        <div className="flex flex-col gap-2" data-stages>
          <div className="text-muted-foreground grid grid-cols-[2.5rem_1fr_1fr_1fr_2rem] gap-2 text-xs">
            <span>Stage</span>
            <span>Moves</span>
            <span>Time (s)</span>
            <span>Increment (ms)</span>
            <span />
          </div>
          <div className="grid grid-cols-[2.5rem_1fr_1fr_1fr_2rem] items-start gap-2">
            <span className="text-muted-foreground pt-2 text-xs">1</span>
            <Field label="" problem={problems.firstMoves}>
              <input
                className={input}
                inputMode="numeric"
                placeholder="rest of the game"
                aria-label="Moves of stage 1"
                value={form.firstMoves}
                onChange={(e) => setForm((previous) => ({ ...previous, firstMoves: e.target.value }))}
              />
            </Field>
            <Field label="" problem={problems.seconds}>
              <input className={input} inputMode="decimal" aria-label="Time (s)" value={form.seconds} onChange={(e) => setForm((previous) => ({ ...previous, seconds: e.target.value }))} />
            </Field>
            <Field label="" problem={problems.incrementMs}>
              <input className={input} inputMode="numeric" aria-label="Increment (ms)" value={form.incrementMs} onChange={(e) => setForm((previous) => ({ ...previous, incrementMs: e.target.value }))} />
            </Field>
            <span />
          </div>
          {form.stages.map((stage, index) => (
            <div key={index} className="grid grid-cols-[2.5rem_1fr_1fr_1fr_2rem] items-start gap-2" data-stage>
              <span className="text-muted-foreground pt-2 text-xs">{index + 2}</span>
              <Field label="" problem={problems[`stage${index}.moves`]}>
                <input className={input} inputMode="numeric" placeholder="rest of the game" aria-label={`Moves of stage ${index + 2}`} value={stage.moves} onChange={(e) => setStage(index, 'moves', e.target.value)} />
              </Field>
              <Field label="" problem={problems[`stage${index}.seconds`]}>
                <input className={input} inputMode="decimal" aria-label={`Time of stage ${index + 2} (s)`} value={stage.seconds} onChange={(e) => setStage(index, 'seconds', e.target.value)} />
              </Field>
              <Field label="" problem={problems[`stage${index}.incrementMs`]}>
                <input className={input} inputMode="numeric" aria-label={`Increment of stage ${index + 2} (ms)`} value={stage.incrementMs} onChange={(e) => setStage(index, 'incrementMs', e.target.value)} />
              </Field>
              <Button type="button" variant="ghost" className="h-9 px-2" aria-label={`Remove stage ${index + 2}`} onClick={() => setForm((previous) => ({ ...previous, stages: previous.stages.filter((_, at) => at !== index) }))}>
                ×
              </Button>
            </div>
          ))}
          <div className="flex items-center gap-3">
            <Button
              type="button"
              variant="outline"
              className="h-8"
              disabled={form.stages.length >= MAX_STAGES - 1}
              onClick={() => setForm((previous) => ({ ...previous, stages: [...previous.stages, { moves: '', seconds: '60', incrementMs: '0' }] }))}
            >
              + Add a stage
            </Button>
            <span className="text-muted-foreground text-xs">A stage with moves is followed by the next; the last one with moves starts again.</span>
          </div>
        </div>
      )}
      {perSide != null && perSide > 0 && (
        <span className="text-muted-foreground text-xs" data-clock-estimate>
          {clockText(form)} · about {Math.round(perSide / 60_000) || '<1'} min per side for 60 moves
        </span>
      )}
    </div>
  );
}

function Openings({
  form,
  books,
  problems,
  set,
  setForm,
}: {
  form: TournamentForm;
  books: BookView[];
  problems: Record<string, string>;
  set: Setter;
  setForm: FormUpdate;
}) {
  const [chosenKind, setKind] = useState<PositionKind>(() => positionKindOf(form));
  // a template or a clone changes the positions from outside: follow it unless the text box was just chosen empty
  const derived = positionKindOf(form);
  useEffect(() => {
    if (derived === 'book' || (derived !== 'initial' && derived !== chosenKind) || (derived === 'initial' && chosenKind === 'book')) {
      setKind(derived);
    }
  }, [derived]);
  // Chess960 numbers stay chosen only in Chess960
  const kind = chosenKind === 'numbers' && form.variant !== 'chess960' ? 'initial' : chosenKind;
  const shown = shownFields(form, kind, 0, form.tablebaseOn);
  const choosable = choosableBooks(books, form.variant);
  const chosen = choosable.find((book) => book.id === form.book);
  const options = useMemo(
    () =>
      form.variant === 'chess960'
        ? [
            { value: 'initial' as const, label: 'Drawn at the start' },
            { value: 'numbers' as const, label: 'Chess960 numbers' },
            { value: 'fens' as const, label: 'FEN list' },
            { value: 'book' as const, label: 'Opening book' },
          ]
        : [
            { value: 'initial' as const, label: 'Initial position' },
            { value: 'fens' as const, label: 'FEN list' },
            { value: 'book' as const, label: 'Opening book' },
          ],
    [form.variant],
  );
  const choose = (next: PositionKind) => {
    setKind(next);
    setForm((previous) => ({
      ...previous,
      source: next === 'book' ? 'book' : 'positions',
      // once, when a book is chosen: 2 games per encounter play every opening with both colours
      gamesPerEncounter: next === 'book' && previous.source !== 'book' ? 2 : previous.gamesPerEncounter,
      startFens: next === kind || next === 'book' ? previous.startFens : '',
    }));
  };
  return (
    <div className="flex flex-col gap-3">
      <Field label="Start positions from">
        <Segments label="Start positions from" small options={options} value={kind} onChange={choose} />
      </Field>
      {(kind === 'fens' || kind === 'numbers') && (
        <Field
          label={kind === 'numbers' ? 'Chess960 positions' : 'FENs'}
          problem={problems.startFens}
          hint={
            kind === 'numbers'
              ? 'Numbers 0–959, separated by commas or one per line, used in turn.'
              : `One FEN per line, used ${form.positionsPer === 'encounter' ? 'pairing by pairing' : 'round by round'}.`
          }
        >
          <textarea className={`${input} h-24 py-1 font-mono text-xs`} value={form.startFens} onChange={(e) => set('startFens', e.target.value)} />
        </Field>
      )}
      {kind === 'book' && (
        <div className="grid gap-3 sm:grid-cols-2">
          <Field
            label="Book"
            problem={problems.book}
            hint={
              choosable.length === 0 ? (
                <>
                  No {form.variant === 'chess960' ? 'Chess960 ' : ''}book yet:{' '}
                  <Link href="/opening-books" className="underline">
                    upload one
                  </Link>
                </>
              ) : chosen ? (
                `${chosen.openings} openings · ${chosen.format.toUpperCase()}${chosen.mine ? '' : ` · shared by ${chosen.owner}`}`
              ) : undefined
            }
          >
            <select className={input} value={form.book} onChange={(e) => set('book', e.target.value)}>
              <option value="">Choose a book…</option>
              {choosable.map((book) => (
                <option key={book.id} value={book.id}>
                  {book.name} ({book.openings}){book.mine ? '' : ' · shared'}
                </option>
              ))}
            </select>
          </Field>
          <Field label="Order">
            <select className={input} value={form.bookOrder} onChange={(e) => set('bookOrder', e.target.value as TournamentForm['bookOrder'])}>
              <option value="sequential">In order</option>
              <option value="random">Random</option>
            </select>
          </Field>
          {form.bookOrder === 'sequential' && (
            <Field label="From line" problem={problems.bookStart}>
              <input className={input} inputMode="numeric" value={form.bookStart} onChange={(e) => set('bookStart', e.target.value)} />
            </Field>
          )}
          {chosen?.format !== 'epd' && (
            <Field label="At most plies" problem={problems.bookPlies} hint="Of each PGN line; empty for the whole line">
              <input className={input} inputMode="numeric" value={form.bookPlies} onChange={(e) => set('bookPlies', e.target.value)} />
            </Field>
          )}
          <p className="text-muted-foreground text-xs sm:col-span-2">
            {form.gamesPerEncounter === 2
              ? 'Two games per encounter play every opening with both colours.'
              : 'One game per encounter plays each opening with one colour; a second cycle plays it with the other.'}
          </p>
        </div>
      )}
      {shown.positionsPer && (
        <Field
          label="Positions per"
          hint={form.positionsPer === 'encounter' ? 'Each pairing gets its own position.' : 'All boards of a round play the same position.'}
        >
          <Segments
            label="Positions per"
            small
            options={[
              { value: 'round', label: 'Round (all boards the same)' },
              { value: 'encounter', label: 'Pairing' },
            ]}
            value={form.positionsPer}
            onChange={(positionsPer) => set('positionsPer', positionsPer)}
          />
        </Field>
      )}
    </div>
  );
}

function Engines({ form, problems, set }: { form: TournamentForm; problems: Record<string, string>; set: Setter }) {
  return (
    <div className="grid gap-3 sm:grid-cols-2">
      <Field label="MultiPV" problem={problems.multiPv} hint="Lines each engine searches, 1 to 8">
        <input className={input} type="number" min={1} max={8} value={form.multiPv} onChange={(e) => set('multiPv', e.target.value)} />
      </Field>
      <Field
        label="Games per engine at once"
        problem={problems.maxParallel}
        hint={roundByRoundHint(form.roundMode, form.maxParallel) ?? "As many as the owners' limits allow; set a limit to lower that."}
      >
        <select className={input} value={form.maxParallel} onChange={(e) => set('maxParallel', Number(e.target.value))}>
          {parallelChoices(form.maxParallel).map((choice) => (
            <option key={choice} value={choice}>
              {parallelChoiceText(choice)}
            </option>
          ))}
        </select>
      </Field>
      <div className="sm:col-span-2">
        <Switch checked={form.ponder} onCheckedChange={(on) => set('ponder', on)} label="Ponder" />
      </div>
    </div>
  );
}

/** The piece limits to choose from: 3 to what the server has, and a stored limit above that, kept as it was. */
function pieceChoices(serverPieces: number, current: string): string[] {
  const choices = Array.from({ length: Math.max(serverPieces - 2, 0) }, (_, i) => String(i + 3));
  return current !== '' && !choices.includes(current) ? [...choices, current] : choices;
}

const RESULTS = { all: 'wins and draws', decisive: 'only wins', draws: 'only draws' } as const;

/**
 * The adjudication rules (F15, F16): a preset as segments, and one row per rule with its switch, its values in words
 * and Change, which opens its fields in place.
 */
function Adjudication({
  form,
  problems,
  set,
  setForm,
  serverPieces,
}: {
  form: TournamentForm;
  problems: Record<string, string>;
  set: Setter;
  setForm: FormUpdate;
  serverPieces: number;
}) {
  const [open, setOpen] = useState<string | null>(null);
  // Custom stays chosen while the rules still match a preset, until another preset is chosen
  const [custom, setCustom] = useState(false);
  const current = custom ? 'custom' : presetOf(form, serverPieces);
  const choose = (which: 'none' | 'fishtest' | 'tcec' | 'custom') => {
    setCustom(which === 'custom');
    if (which === 'none') {
      setForm((previous) => ({ ...previous, drawOn: false, winOn: false, limitOn: false, tablebaseOn: false }));
    } else if (which === 'custom') {
      setOpen('draw');
    } else {
      setForm((previous) => preset(previous, which, serverPieces));
    }
  };
  const rows = [
    {
      key: 'draw',
      name: 'Draw rule',
      explain: 'Both engines see a level position.',
      on: form.drawOn,
      toggle: (on: boolean) => set('drawOn', on),
      words: `from move ${form.drawFromMove}, ${form.drawMoves} moves within ±${form.drawWithin}${form.drawQuietOnly ? ', quiet moves only' : ''}`,
      fields: (
        <>
          <Field label="From move" problem={problems.drawFromMove}>
            <input className={input} inputMode="numeric" value={form.drawFromMove} onChange={(e) => set('drawFromMove', e.target.value)} />
          </Field>
          <Field label="For moves" problem={problems.drawMoves}>
            <input className={input} inputMode="numeric" value={form.drawMoves} onChange={(e) => set('drawMoves', e.target.value)} />
          </Field>
          <Field label="Within ± (pawns)" problem={problems.drawWithin}>
            <input className={input} inputMode="decimal" value={form.drawWithin} onChange={(e) => set('drawWithin', e.target.value)} />
          </Field>
          <label className="flex items-center gap-2 self-end pb-2 text-sm" title="No capture and no pawn move during those moves (TCEC)">
            <input type="checkbox" checked={form.drawQuietOnly} onChange={(e) => set('drawQuietOnly', e.target.checked)} />
            <span>Quiet moves only</span>
          </label>
        </>
      ),
    },
    {
      key: 'win',
      name: 'Win rule',
      explain: 'An engine sees itself clearly lost.',
      on: form.winOn,
      toggle: (on: boolean) => set('winOn', on),
      words: `${form.winMoves} moves behind by ${form.winMargin}${form.winBothAgree ? ', both agree' : ''}`,
      fields: (
        <>
          <Field label="For moves" problem={problems.winMoves}>
            <input className={input} inputMode="numeric" value={form.winMoves} onChange={(e) => set('winMoves', e.target.value)} />
          </Field>
          <Field label="Behind by (pawns)" problem={problems.winMargin}>
            <input className={input} inputMode="decimal" value={form.winMargin} onChange={(e) => set('winMargin', e.target.value)} />
          </Field>
          <label className="col-span-2 flex items-center gap-2 self-end pb-2 text-sm" title="The winning engine must see itself as far ahead">
            <input type="checkbox" checked={form.winBothAgree} onChange={(e) => set('winBothAgree', e.target.checked)} />
            <span>Both engines must agree</span>
          </label>
        </>
      ),
    },
    {
      key: 'limit',
      name: 'Move limit',
      explain: 'A draw after a number of moves.',
      on: form.limitOn,
      toggle: (on: boolean) => set('limitOn', on),
      words: `a draw after ${form.maxMoves} moves`,
      fields: (
        <Field label="Moves" problem={problems.maxMoves}>
          <input className={input} inputMode="numeric" value={form.maxMoves} onChange={(e) => set('maxMoves', e.target.value)} />
        </Field>
      ),
    },
    ...(shownFields(form, positionKindOf(form), serverPieces, form.tablebaseOn).tablebases
      ? [
          {
            key: 'tablebase',
            name: 'Tablebases',
            explain: 'The Syzygy tables decide.',
            on: form.tablebaseOn,
            toggle: (on: boolean) => setForm((previous) => (on ? tablebasesOn(previous, serverPieces) : { ...previous, tablebaseOn: false })),
            words: `up to ${form.tablebasePieces} pieces, ${RESULTS[form.tablebaseResults]}${form.tablebaseIgnore50 ? ', 50-move rule ignored' : ''}`,
            fields: (
              <>
                <Field
                  label="Up to"
                  problem={problems.tablebasePieces}
                  hint={serverPieces > 0 ? `This server has up to ${serverPieces}` : 'This server has no tablebases now'}
                >
                  <select className={input} value={form.tablebasePieces} onChange={(e) => set('tablebasePieces', e.target.value)}>
                    {pieceChoices(serverPieces, form.tablebasePieces).map((pieces) => (
                      <option key={pieces} value={pieces}>
                        {pieces} pieces
                      </option>
                    ))}
                  </select>
                </Field>
                <Field label="Decide">
                  <select className={input} value={form.tablebaseResults} onChange={(e) => set('tablebaseResults', e.target.value as TournamentForm['tablebaseResults'])}>
                    <option value="all">wins and draws</option>
                    <option value="decisive">only wins</option>
                    <option value="draws">only draws</option>
                  </select>
                </Field>
                <label className="col-span-2 flex items-center gap-2 self-end pb-2 text-sm" title="A win the 50-move rule would turn into a draw still counts as a win">
                  <input type="checkbox" checked={form.tablebaseIgnore50} onChange={(e) => set('tablebaseIgnore50', e.target.checked)} />
                  <span>Ignore the 50-move rule</span>
                </label>
              </>
            ),
          },
        ]
      : []),
  ];
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap items-center gap-2">
        <Segments
          label="Adjudication preset"
          small
          options={[
            { value: 'none', label: 'None' },
            { value: 'fishtest', label: 'Fishtest' },
            { value: 'tcec', label: 'TCEC' },
            { value: 'custom', label: 'Custom' },
          ]}
          value={current}
          onChange={choose}
        />
        <span className="text-muted-foreground text-xs">Ends decided games early, from the engines&apos; own scores.</span>
      </div>
      <div className="divide-y divide-border rounded-md border border-border text-sm" data-rules>
        {rows.map((row) => (
          <div key={row.key} className="px-2 py-1.5" data-rule={row.key}>
            <div className="flex items-center gap-3">
              <Switch checked={row.on} onCheckedChange={row.toggle} label="" small ariaLabel={row.name} />
              <span className="w-24 shrink-0 font-medium" title={row.explain}>
                {row.name}
              </span>
              <span className="text-muted-foreground min-w-0 flex-1 truncate text-xs">{row.on ? row.words : 'off'}</span>
              <button type="button" className="text-primary text-xs hover:underline" onClick={() => setOpen(open === row.key ? null : row.key)}>
                {open === row.key ? 'Done' : 'Change'}
              </button>
            </div>
            {open === row.key && (
              <>
                <p className="text-muted-foreground mt-1 text-xs">{row.explain}</p>
                <div className="mt-2 mb-1 grid grid-cols-2 gap-2 sm:grid-cols-4">{row.fields}</div>
              </>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}

/** The tiebreaks after points (F38): ordered chips, each with move left and remove, and "+ add" for the rest. */
function Tiebreaks({ form, set }: { form: TournamentForm; set: Setter }) {
  const chosen = form.tiebreaks ?? defaultTiebreaks(form.format);
  const rest = TIEBREAKS.filter((each) => !chosen.includes(each.key));
  const formatName = form.format === 'gauntlet' ? 'a gauntlet' : form.format === 'swiss' ? 'a Swiss' : 'a round robin';
  const change = (next: string[]) => set('tiebreaks', next);
  return (
    <Field
      label="Tiebreaks"
      hint={
        <>
          {form.tiebreaks == null ? `The default of ${formatName}. ` : ''}
          Equal points are separated by each in turn; a place none of them separates is shared.
          {form.tiebreaks != null && (
            <>
              {' '}
              <button type="button" className="text-primary hover:underline" onClick={() => set('tiebreaks', null)} data-tiebreaks-default>
                Back to the default
              </button>
            </>
          )}
        </>
      }
    >
      <div className="flex flex-wrap items-center gap-1.5" data-tiebreaks>
        {chosen.length === 0 && <span className="text-muted-foreground text-xs">Points only</span>}
        {chosen.map((key, at) => {
          const tiebreak = TIEBREAKS.find((each) => each.key === key);
          return (
            <span key={key} className="inline-flex items-center gap-1 rounded-full border border-border px-2 py-0.5 text-xs" title={tiebreak?.name} data-tiebreak={key}>
              <span className="text-muted-foreground tabular-nums">{at + 1}.</span>
              <span className="font-medium">{tiebreak?.label ?? key}</span>
              <span className="text-muted-foreground max-sm:hidden">{tiebreak?.name}</span>
              {at > 0 && (
                <button
                  type="button"
                  className="text-muted-foreground hover:text-foreground"
                  aria-label={`Move ${tiebreak?.name ?? key} up`}
                  onClick={() => change([...chosen.slice(0, at - 1), key, chosen[at - 1], ...chosen.slice(at + 1)])}
                >
                  ←
                </button>
              )}
              <button
                type="button"
                className="text-muted-foreground hover:text-foreground"
                aria-label={`Remove ${tiebreak?.name ?? key}`}
                onClick={() => change(chosen.filter((each) => each !== key))}
              >
                ×
              </button>
            </span>
          );
        })}
        {chosen.length < MAX_TIEBREAKS && rest.length > 0 && (
          <select
            className="h-7 w-auto rounded-full border border-border bg-background px-2 text-xs"
            value=""
            aria-label="Add a tiebreak"
            onChange={(e) => e.target.value && change([...chosen, e.target.value])}
            data-tiebreak-add
          >
            <option value="">+ add</option>
            {rest.map((each) => (
              <option key={each.key} value={each.key}>
                {each.label} · {each.name}
              </option>
            ))}
          </select>
        )}
      </div>
    </Field>
  );
}
