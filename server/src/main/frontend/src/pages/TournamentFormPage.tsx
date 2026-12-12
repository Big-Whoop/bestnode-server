import { useEffect, useState, type ReactNode } from 'react';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { RequestFailed, tournamentsApi, usePolled } from '@/lib/api';
import { navigate } from '@/lib/router';
import { emptyForm, formField, formOf, settingsOf, type TournamentForm } from '@/lib/tournamentForm';

const input =
  'h-8 w-full rounded-md border border-border bg-background px-2 text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring';

function Field({ label, problem, hint, children }: { label: string; problem?: string; hint?: string; children: ReactNode }) {
  return (
    <label className="flex flex-col gap-1 text-sm">
      <span className="font-medium">{label}</span>
      {children}
      {problem ? (
        <span className="text-xs text-red-700 dark:text-red-400">{problem}</span>
      ) : (
        hint && <span className="text-muted-foreground text-xs">{hint}</span>
      )}
    </label>
  );
}

/** Creates a tournament, or changes one before its start. */
/**
 * Creates a tournament, changes one (`id`), or creates one with the settings of another (`from`: a clone, whose
 * entries are made anew).
 */
export function TournamentFormPage({ id, from }: { id?: string; from?: string }) {
  const [form, setForm] = useState<TournamentForm>(emptyForm);
  const [loaded, setLoaded] = useState(id == null && from == null);
  const [problems, setProblems] = useState<Record<string, string>>({});
  const [failure, setFailure] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const { data: clients } = usePolled(tournamentsApi.clients, null);
  const [extra, setExtra] = useState('');

  useEffect(() => {
    const source = id ?? from;
    if (source == null) {
      return;
    }
    tournamentsApi
      .get(source)
      .then((view) => {
        const loadedForm = formOf(view.settings);
        setForm(id == null ? { ...loadedForm, name: `${loadedForm.name} (copy)` } : loadedForm);
        setLoaded(true);
      })
      .catch((error: Error) => setFailure(error.message));
  }, [id, from]);

  const set = <K extends keyof TournamentForm>(key: K, value: TournamentForm[K]) =>
    setForm((previous) => ({ ...previous, [key]: value }));

  const submit = async () => {
    const { settings, problems: found } = settingsOf(form);
    setProblems(found);
    setFailure(null);
    if (!settings) {
      return;
    }
    setBusy(true);
    try {
      const view = id == null ? await tournamentsApi.create(settings) : await tournamentsApi.update(id, settings);
      navigate(`/tournaments/${encodeURIComponent(view.id)}`);
    } catch (error) {
      if (error instanceof RequestFailed && formField(error.failure.field)) {
        setProblems({ [formField(error.failure.field)!]: error.failure.reason });
      } else {
        setFailure((error as Error).message);
      }
    } finally {
      setBusy(false);
    }
  };

  const names = [...new Set([...(clients ?? []).map((client) => client.name), ...form.allowedClients])].sort();

  if (!loaded) {
    return <p className="text-muted-foreground p-4 text-sm">{failure ?? 'Loading the tournament…'}</p>;
  }

  return (
    <Card className="mx-auto max-w-2xl">
      <CardHeader>
        <div>
          <Link href={id ?? from ? `/tournaments/${encodeURIComponent((id ?? from)!)}` : '/tournaments'} className="text-muted-foreground text-xs hover:underline">
            ← Back
          </Link>
          <h1 className="font-semibold">{id ? 'Change the tournament' : from ? 'Clone the tournament' : 'New tournament'}</h1>
        </div>
      </CardHeader>
      <CardContent>
        <form
          className="grid gap-4 sm:grid-cols-2"
          onSubmit={(event) => {
            event.preventDefault();
            void submit();
          }}
        >
          <div className="sm:col-span-2">
            <Field label="Name" problem={problems.name}>
              <input className={input} value={form.name} maxLength={80} onChange={(e) => set('name', e.target.value)} />
            </Field>
          </div>
          <Field label="Format">
            <select className={input} value={form.format} onChange={(e) => set('format', e.target.value as TournamentForm['format'])}>
              <option value="round-robin">Round robin</option>
              <option value="double-round-robin">Double round robin</option>
            </select>
          </Field>
          <Field
            label="Rounds"
            hint="Round by round: a round starts when every game of the round before has ended. Available opponents: a game starts as soon as both engines are free."
          >
            <select className={input} value={form.roundMode} onChange={(e) => set('roundMode', e.target.value as TournamentForm['roundMode'])}>
              <option value="round-by-round">Round by round</option>
              <option value="available-opponents">Available opponents</option>
            </select>
          </Field>
          <div className="grid grid-cols-2 gap-2">
            <Field label="Minutes" problem={problems.minutes}>
              <input className={input} inputMode="decimal" value={form.minutes} onChange={(e) => set('minutes', e.target.value)} />
            </Field>
            <Field label="Increment (s)" problem={problems.incrementSeconds}>
              <input
                className={input}
                inputMode="decimal"
                value={form.incrementSeconds}
                onChange={(e) => set('incrementSeconds', e.target.value)}
              />
            </Field>
          </div>
          <Field label="MultiPV" problem={problems.multiPv} hint="Lines each engine searches, 1 to 8">
            <input className={input} type="number" min={1} max={8} value={form.multiPv} onChange={(e) => set('multiPv', e.target.value)} />
          </Field>
          <label className="flex items-center gap-2 self-end pb-2 text-sm">
            <input type="checkbox" checked={form.ponder} onChange={(e) => set('ponder', e.target.checked)} />
            <span className="font-medium">Ponder</span>
          </label>
          <Field label="Max. entries" problem={problems.maxEntrants} hint="Empty for no limit">
            <input className={input} type="number" min={2} max={64} value={form.maxEntrants} onChange={(e) => set('maxEntrants', e.target.value)} />
          </Field>
          <Field label="Absence allowed (min)" problem={problems.absentMinutes} hint="Then the entry is withdrawn">
            <input className={input} inputMode="decimal" value={form.absentMinutes} onChange={(e) => set('absentMinutes', e.target.value)} />
          </Field>
          <Field
            label="Overtime (h)"
            problem={problems.overtimeHours}
            hint="How long interrupted games may still be resumed after the last other game; 0 forfeits them at once"
          >
            <input className={input} inputMode="decimal" value={form.overtimeHours} onChange={(e) => set('overtimeHours', e.target.value)} />
          </Field>
          <fieldset className="flex flex-col gap-2 text-sm sm:col-span-2">
            <legend className="mb-1 font-medium">Entries</legend>
            <div className="flex gap-4">
              {(['open', 'closed'] as const).map((access) => (
                <label key={access} className="flex items-center gap-2">
                  <input type="radio" name="access" checked={form.access === access} onChange={() => set('access', access)} />
                  {access === 'open' ? 'Open to every client' : 'Closed: only these clients'}
                </label>
              ))}
            </div>
            {form.access === 'closed' && (
              <div className="flex flex-col gap-2 rounded-md border border-border p-2">
                {names.length === 0 && <span className="text-muted-foreground text-xs">No known client yet.</span>}
                <div className="flex flex-wrap gap-x-4 gap-y-1">
                  {names.map((name) => (
                    <label key={name} className="flex items-center gap-2">
                      <input
                        type="checkbox"
                        checked={form.allowedClients.includes(name)}
                        onChange={(e) =>
                          set(
                            'allowedClients',
                            e.target.checked
                              ? [...form.allowedClients, name]
                              : form.allowedClients.filter((client) => client !== name),
                          )
                        }
                      />
                      {name}
                    </label>
                  ))}
                </div>
                <div className="flex gap-2">
                  <input className={input} placeholder="Another client's name" value={extra} onChange={(e) => setExtra(e.target.value)} />
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => {
                      const name = extra.trim();
                      if (name && !form.allowedClients.includes(name)) {
                        set('allowedClients', [...form.allowedClients, name]);
                      }
                      setExtra('');
                    }}
                  >
                    Add
                  </Button>
                </div>
              </div>
            )}
          </fieldset>
          <div className="sm:col-span-2">
            <Field label="Start positions" problem={problems.startFens} hint="One FEN per line, used round by round; empty for the standard position">
              <textarea
                className={`${input} h-24 py-1 font-mono text-xs`}
                value={form.startFens}
                onChange={(e) => set('startFens', e.target.value)}
              />
            </Field>
          </div>
          {failure && <p className="text-sm text-red-700 sm:col-span-2 dark:text-red-400">{failure}</p>}
          <div className="flex gap-2 sm:col-span-2">
            <Button type="submit" disabled={busy}>
              {id ? 'Save' : 'Create'}
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
