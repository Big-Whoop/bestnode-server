import { useEffect, useState, type ReactNode } from 'react';
import { Field, input, Redirect } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { booksApi, RequestFailed, tournamentsApi, usePolled } from '@/lib/api';
import { parallelChoices, parallelChoiceText, roundByRoundHint } from '@/lib/parallel';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import {
  autoJoinFillable,
  choosableBooks,
  emptyForm,
  engineLack,
  formField,
  lackLabel,
  formOf,
  MAX_CYCLES,
  MAX_GAMES,
  preset,
  settingsOf,
  slotLacks,
  tablebasesOn,
  type TournamentForm,
} from '@/lib/tournamentForm';
import { sizeText, totalGames } from '@/lib/schedule';
import type { BookView, ClientView, Slot } from '@/lib/types';
import { cn } from '@/lib/utils';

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
  const { site, account, loaded: sessionLoaded } = useSession();
  const serverPieces = site?.tablebasePieces ?? 0;
  const { data: clients } = usePolled(() => (account ? tournamentsApi.clients() : Promise.resolve([])), null, [account?.username]);
  const { data: books } = usePolled(() => (account ? booksApi.list() : Promise.resolve([])), null, [account?.username]);

  useEffect(() => {
    const source = id ?? from;
    if (source == null) {
      return;
    }
    tournamentsApi
      .get(source)
      .then((view) => {
        const loadedForm = formOf(view.settings, id == null ? { owner: account?.username ?? null } : undefined);
        setForm(id == null ? { ...loadedForm, name: `${loadedForm.name} (copy)` } : loadedForm);
        setLoaded(true);
      })
      .catch((error: Error) => setFailure(error.message));
    // The clone keeps only the signed-in user's engines, so it waits for the session.
  }, [id, from, account?.username]);

  const set = <K extends keyof TournamentForm>(key: K, value: TournamentForm[K]) =>
    setForm((previous) => ({ ...previous, [key]: value }));

  const submit = async () => {
    const { settings, problems: found } = settingsOf(form);
    const lacks = slotLacks(form, clients ?? []);
    if (lacks.size > 0 && !found.slots) {
      found.slots = `${lacks.size === 1 ? 'an engine cannot' : `${lacks.size} engines cannot`} play with these settings; remove ${lacks.size === 1 ? 'it' : 'them'} or change the settings`;
    }
    setProblems(found);
    setFailure(null);
    if (!settings || lacks.size > 0) {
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

  if (sessionLoaded && !account) {
    return <Redirect to={`/sign-in?next=${encodeURIComponent(window.location.pathname)}`} />;
  }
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
          <Field
            label="Format"
            hint={
              form.format === 'gauntlet'
                ? 'Challengers play every other engine; the other engines do not play each other.'
                : 'Everyone plays everyone.'
            }
          >
            <select
              className={input}
              value={form.format}
              onChange={(e) => {
                const format = e.target.value as TournamentForm['format'];
                // Once, when Gauntlet is chosen: game pairs, each position with both colours (F17).
                setForm((previous) => ({
                  ...previous,
                  format,
                  gamesPerEncounter: format === 'gauntlet' && previous.format !== 'gauntlet' ? 2 : previous.gamesPerEncounter,
                }));
              }}
            >
              <option value="round-robin">Round robin</option>
              <option value="gauntlet">Gauntlet</option>
            </select>
          </Field>
          <Field
            label="Games per encounter"
            hint={
              form.variant === 'chess960' || form.source === 'book'
                ? '2 games per encounter play every position with both colours.'
                : 'With 2, the second game swaps the colours from the same position.'
            }
          >
            <select
              className={input}
              value={form.gamesPerEncounter}
              onChange={(e) => set('gamesPerEncounter', Number(e.target.value))}
            >
              <option value={1}>1</option>
              <option value={2}>2 (colours swapped, same position)</option>
            </select>
          </Field>
          <Field label="Cycles" problem={problems.cycles} hint="How often the whole schedule is played; every second cycle swaps the colours">
            <input className={input} type="number" min={1} max={MAX_CYCLES} value={form.cycles} onChange={(e) => set('cycles', e.target.value)} />
          </Field>
          <Field label="Variant" hint="Chess960: the back rank in one of 960 arrangements; engines need UCI_Chess960">
            <select
              className={input}
              value={form.variant}
              onChange={(e) => {
                const variant = e.target.value as TournamentForm['variant'];
                // Once, when Chess960 is chosen: 2 games per encounter play every position with both colours.
                setForm((previous) => ({
                  ...previous,
                  variant,
                  gamesPerEncounter: variant === 'chess960' && previous.variant !== 'chess960' ? 2 : previous.gamesPerEncounter,
                  // a book is of one variant (F19)
                  book: variant === previous.variant ? previous.book : '',
                }));
              }}
            >
              <option value="standard">Standard</option>
              <option value="chess960">Chess960</option>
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
            <Field label="Time (s)" problem={problems.seconds}>
              <input className={input} inputMode="decimal" value={form.seconds} onChange={(e) => set('seconds', e.target.value)} />
            </Field>
            <Field label="Increment (ms)" problem={problems.incrementMs}>
              <input
                className={input}
                inputMode="numeric"
                value={form.incrementMs}
                onChange={(e) => set('incrementMs', e.target.value)}
              />
            </Field>
          </div>
          <Field label="MultiPV" problem={problems.multiPv} hint="Lines each engine searches, 1 to 8">
            <input className={input} type="number" min={1} max={8} value={form.multiPv} onChange={(e) => set('multiPv', e.target.value)} />
          </Field>
          <div className="flex items-center gap-6 self-end pb-2 text-sm">
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={form.ponder} onChange={(e) => set('ponder', e.target.checked)} />
              <span className="font-medium">Ponder</span>
            </label>
            <label className="flex items-center gap-2" title="Its games count for the rankings of setups and users">
              <input type="checkbox" checked={form.rated} onChange={(e) => set('rated', e.target.checked)} />
              <span className="font-medium">Rated</span>
            </label>
          </div>
          <Field label="Wait for followers" hint="How long a game waits before its first move for the spectators following into it">
            <select className={input} value={form.followWaitSeconds} onChange={(e) => set('followWaitSeconds', Number(e.target.value))}>
              <option value={0}>Off</option>
              {[10, 15, 20, 25, 30].map((seconds) => (
                <option key={seconds} value={seconds}>
                  {seconds} s
                </option>
              ))}
            </select>
          </Field>
          <Field
            label="Games per engine at once"
            hint={
              roundByRoundHint(form.roundMode, form.maxParallel) ??
              'Engines play up to this many games at the same time if their owner allows it. Parallel games cost an engine speed: see each game\'s machine load.'
            }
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
            <AdjudicationSection
              form={form}
              problems={problems}
              set={set}
              serverPieces={serverPieces}
              onPreset={(which) => setForm((previous) => preset(previous, which, serverPieces))}
              onTablebases={(on) => setForm((previous) => (on ? tablebasesOn(previous, serverPieces) : { ...previous, tablebaseOn: false }))}
            />
          </div>
          <Field label="Who may watch" hint="The tournament, its games and their streams">
            <select className={input} value={form.visibility} onChange={(e) => set('visibility', e.target.value as TournamentForm['visibility'])}>
              <option value="public">Everyone</option>
              <option value="users">Signed-in users</option>
              <option value="participants">Participants only</option>
            </select>
          </Field>
          <Field
            label="Open slots"
            problem={problems.openSlots}
            hint={
              form.format === 'gauntlet'
                ? 'Any signed-in user may fill one, with one engine, in the field; 0 keeps the tournament private for players'
                : 'Any signed-in user may fill one, with one engine; 0 keeps the tournament private for players'
            }
          >
            <input className={input} type="number" min={0} max={64} value={form.openSlots} onChange={(e) => set('openSlots', e.target.value)} />
          </Field>
          <div className="sm:col-span-2">
            <Slots form={form} clients={clients ?? []} problem={problems.slots} onChange={(slots) => set('slots', slots)} />
            <Size form={form} />
          </div>
          <div className="sm:col-span-2">
            <label className={cn('flex items-start gap-2 text-sm', !autoJoinFillable(form) && 'text-muted-foreground')}>
              <input
                type="checkbox"
                className="mt-1"
                checked={form.autoJoin}
                disabled={!autoJoinFillable(form)}
                onChange={(e) => set('autoJoin', e.target.checked)}
                data-auto-join
              />
              <span>
                <span className="font-medium">Fill free slots with auto-join engines at the start</span>
                <span className="block text-muted-foreground text-xs">
                  {autoJoinFillable(form)
                    ? "Engines whose owners let them join matching tournaments by themselves take the open slots still free, and invited users' empty slots, when you start."
                    : 'No open or invited slots'}
                </span>
              </span>
            </label>
          </div>
          <div className="sm:col-span-2">
            <Positions form={form} books={books ?? []} problems={problems} set={set} setForm={setForm} />
          </div>
          {failure && <p className="text-sm text-danger sm:col-span-2">{failure}</p>}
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

/** The schedule's size as the slots and settings stand (F17), in red over the limit. */
function Size({ form }: { form: TournamentForm }) {
  const settings = {
    format: form.format,
    gamesPerEncounter: form.gamesPerEncounter,
    cycles: Number(form.cycles) || 1,
    slots: form.slots,
    openSlots: Number(form.openSlots) || 0,
  };
  const entrants = settings.slots.length + settings.openSlots;
  const challengers = form.format === 'gauntlet' ? form.slots.filter((slot) => slot.challenger).length : 0;
  const total = totalGames(settings, entrants, challengers);
  return (
    <p className={cn('mt-2 text-xs', total > MAX_GAMES ? 'text-danger' : 'text-muted-foreground')} data-size>
      {sizeText(settings)}
      {total > MAX_GAMES ? `, more than the ${MAX_GAMES} a tournament may have` : ''}
    </p>
  );
}

/** The slots section: the owner's own engines and invited users, each one entry; open slots are only a number. */
function Slots({
  form,
  clients,
  problem,
  onChange,
}: {
  /** The form: its slots, and its MultiPV, Ponder and variant, which engines that cannot meet are greyed out for. */
  form: TournamentForm;
  clients: ClientView[];
  problem?: string;
  onChange: (slots: Slot[]) => void;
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
    })),
  );
  // an engine slot by the name its engine is shown under, while its client is connected (F23)
  const slotName = (client: string, engine: string) =>
    `${engines.find((each) => each.client === client && each.engine === engine)?.shown ?? engine} (${client})`;
  const lacks = slotLacks(form, clients);
  const free = engines.filter(
    (candidate) => !slots.some((slot) => slot.engine?.client === candidate.client && slot.engine.engine === candidate.engine),
  );
  const addUser = () => {
    const name = user.trim().toLowerCase();
    if (name) {
      onChange([...slots, { user: name }]);
      setUser('');
    }
  };
  return (
    <fieldset className="flex flex-col gap-2 text-sm">
      <legend className="mb-1 font-medium">Slots</legend>
      <p className="text-muted-foreground text-xs">
        Each slot is one entry: one of your engines, entered at once, or a user who fills it with one of theirs. Empty slots are
        dropped at the start.
      </p>
      <div className="divide-y divide-border rounded-md border border-border">
        {slots.length === 0 && <p className="text-muted-foreground px-2 py-1.5 text-xs">No slot yet.</p>}
        {slots.map((slot, index) => (
          <div key={slot.id ?? `new-${index}`} className="flex items-center gap-2 px-2 py-1">
            <span className="text-muted-foreground w-14 text-xs">{slot.engine ? 'engine' : 'user'}</span>
            <span className="flex min-w-0 flex-1 flex-col">
              <span className="truncate">{slot.engine ? slotName(slot.engine.client, slot.engine.engine) : slot.user}</span>
              {slot.engine && lacks.has(`${slot.engine.client}/${slot.engine.engine}`) && (
                <span className="text-xs text-danger">{lacks.get(`${slot.engine.client}/${slot.engine.engine}`)}</span>
              )}
            </span>
            {form.format === 'gauntlet' && (
              <label className="flex items-center gap-1.5 text-xs" title="A challenger plays every engine of the field">
                <input
                  type="checkbox"
                  checked={slot.challenger === true}
                  onChange={(e) =>
                    onChange(slots.map((other, at) => (at === index ? { ...other, challenger: e.target.checked || undefined } : other)))
                  }
                />
                Challenger
              </label>
            )}
            <Button type="button" variant="ghost" onClick={() => onChange(slots.filter((_, other) => other !== index))}>
              Remove
            </Button>
          </div>
        ))}
      </div>
      {problem && <span className="text-xs text-danger">{problem}</span>}
      <div className="grid gap-2 sm:grid-cols-2">
        <div className="flex gap-2">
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
              <option
                key={`${candidate.client}/${candidate.engine}`}
                value={index}
                disabled={candidate.lack != null}
                title={candidate.lack ?? undefined}
              >
                {candidate.shown} ({candidate.client})
                {candidate.lack ? ` (${lackLabel(candidate.lack)})` : ''}
              </option>
            ))}
          </select>
        </div>
        <div className="flex gap-2">
          <input
            className={input}
            list="bestnode-usernames"
            placeholder="Add a user…"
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
            Add
          </Button>
        </div>
      </div>
    </fieldset>
  );
}

/**
 * Where start positions come from: the start position, FENs or Chess960 positions, or an opening book (F19); and
 * whether all boards of a round share one or each pairing has its own.
 */
function Positions({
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
  setForm: (update: (previous: TournamentForm) => TournamentForm) => void;
}) {
  const choosable = choosableBooks(books, form.variant);
  const chosen = choosable.find((book) => book.id === form.book);
  return (
    <section className="flex flex-col gap-2" data-section="positions">
      <div className="grid gap-2 sm:grid-cols-2">
        <Field label="Start positions from">
          <select
            className={input}
            value={form.source}
            onChange={(e) => {
              const source = e.target.value as TournamentForm['source'];
              // Once, when a book is chosen: 2 games per encounter play every opening with both colours.
              setForm((previous) => ({
                ...previous,
                source,
                gamesPerEncounter: source === 'book' && previous.source !== 'book' ? 2 : previous.gamesPerEncounter,
              }));
            }}
          >
            <option value="positions">{form.variant === 'chess960' ? 'Chess960 positions or FENs' : 'Start position or FENs'}</option>
            <option value="book">Opening book</option>
          </select>
        </Field>
        <Field
          label="Positions"
          hint={form.positionsPer === 'encounter' ? 'Each pairing gets its own position, played with both colours with 2 games per encounter.' : 'All boards of a round play the same position.'}
        >
          <select className={input} value={form.positionsPer} onChange={(e) => set('positionsPer', e.target.value as TournamentForm['positionsPer'])}>
            <option value="round">Per round (all boards the same)</option>
            <option value="encounter">Per pairing</option>
          </select>
        </Field>
      </div>
      {form.source === 'positions' ? (
        <Field
          label={form.variant === 'chess960' ? 'Chess960 positions' : 'Start positions'}
          problem={problems.startFens}
          hint={
            form.variant === 'chess960'
              ? `Numbers 0–959, separated by commas or one per line; or one FEN per line; empty: one drawn per ${form.positionsPer === 'encounter' ? 'pairing' : 'round'} at the start`
              : `One FEN per line, used ${form.positionsPer === 'encounter' ? 'pairing by pairing' : 'round by round'}; empty for the standard position`
          }
        >
          <textarea className={`${input} h-24 py-1 font-mono text-xs`} value={form.startFens} onChange={(e) => set('startFens', e.target.value)} />
        </Field>
      ) : (
        <div className="grid gap-2 rounded-md border border-border p-2 sm:grid-cols-3">
          <div className="sm:col-span-3">
            <Field
              label="Opening book"
              problem={problems.book}
              hint={
                choosable.length === 0 ? (
                  <>
                    No {form.variant === 'chess960' ? 'Chess960 ' : ''}book yet: <Link href="/opening-books" className="underline">upload one</Link>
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
          </div>
          <Field label="Order">
            <select className={input} value={form.bookOrder} onChange={(e) => set('bookOrder', e.target.value as TournamentForm['bookOrder'])}>
              <option value="sequential">In order</option>
              <option value="random">Random</option>
            </select>
          </Field>
          {form.bookOrder === 'sequential' ? (
            <Field label="From line" problem={problems.bookStart}>
              <input className={input} inputMode="numeric" value={form.bookStart} onChange={(e) => set('bookStart', e.target.value)} />
            </Field>
          ) : (
            <span />
          )}
          {chosen?.format !== 'epd' ? (
            <Field label="At most plies" problem={problems.bookPlies} hint="Of each PGN line; empty for the whole line">
              <input className={input} inputMode="numeric" value={form.bookPlies} onChange={(e) => set('bookPlies', e.target.value)} />
            </Field>
          ) : (
            <span />
          )}
          <p className="text-muted-foreground text-xs sm:col-span-3">
            {form.gamesPerEncounter === 2
              ? 'Two games per encounter play every opening with both colours.'
              : 'One game per encounter plays each opening with one colour; a second cycle plays it with the other.'}
          </p>
        </div>
      )}
    </section>
  );
}

/** The piece limits to choose from: 3 to what the server has, and a stored limit above that, kept as it was. */
function pieceChoices(serverPieces: number, current: string): string[] {
  const choices = Array.from({ length: Math.max(serverPieces - 2, 0) }, (_, i) => String(i + 3));
  return current !== '' && !choices.includes(current) ? [...choices, current] : choices;
}

type Setter = <K extends keyof TournamentForm>(key: K, value: TournamentForm[K]) => void;

/** One rule of the adjudication section: a switch and, while it is on, its fields. */
function Rule({ label, on, onChange, children }: { label: string; on: boolean; onChange: (on: boolean) => void; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-2 rounded-md border border-border p-2">
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" checked={on} onChange={(e) => onChange(e.target.checked)} />
        <span className="font-medium">{label}</span>
      </label>
      {on && <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">{children}</div>}
    </div>
  );
}

/**
 * The adjudication rules (F15): draw rule, win rule and move limit, with the Fishtest and TCEC presets; and the
 * tablebases (F16) when the server has them or the settings already use them.
 */
function AdjudicationSection({
  form,
  problems,
  set,
  serverPieces,
  onPreset,
  onTablebases,
}: {
  form: TournamentForm;
  problems: Record<string, string>;
  set: Setter;
  serverPieces: number;
  onPreset: (which: 'fishtest' | 'tcec') => void;
  onTablebases: (on: boolean) => void;
}) {
  return (
    <section className="flex flex-col gap-2" data-section="adjudication">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-sm font-medium">Adjudication</span>
        <span className="text-muted-foreground text-xs">ends decided games early, from the engines&apos; own scores</span>
        <span className="ml-auto flex gap-2">
          <Button type="button" variant="outline" className="h-7 px-2" onClick={() => onPreset('fishtest')}>
            Fishtest
          </Button>
          <Button type="button" variant="outline" className="h-7 px-2" onClick={() => onPreset('tcec')}>
            TCEC
          </Button>
        </span>
      </div>
      <Rule label="Draw rule: both engines see a level position" on={form.drawOn} onChange={(on) => set('drawOn', on)}>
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
      </Rule>
      <Rule label="Win rule: an engine sees itself clearly lost" on={form.winOn} onChange={(on) => set('winOn', on)}>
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
      </Rule>
      <Rule label="Move limit: a draw after a number of moves" on={form.limitOn} onChange={(on) => set('limitOn', on)}>
        <Field label="Moves" problem={problems.maxMoves}>
          <input className={input} inputMode="numeric" value={form.maxMoves} onChange={(e) => set('maxMoves', e.target.value)} />
        </Field>
      </Rule>
      {(serverPieces > 0 || form.tablebaseOn) && (
        <Rule label="Tablebases: the Syzygy tables decide" on={form.tablebaseOn} onChange={onTablebases}>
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
            <select
              className={input}
              value={form.tablebaseResults}
              onChange={(e) => set('tablebaseResults', e.target.value as TournamentForm['tablebaseResults'])}
            >
              <option value="all">wins and draws</option>
              <option value="decisive">only wins</option>
              <option value="draws">only draws</option>
            </select>
          </Field>
          <label
            className="col-span-2 flex items-center gap-2 self-end pb-2 text-sm"
            title="A win the 50-move rule would turn into a draw still counts as a win"
          >
            <input type="checkbox" checked={form.tablebaseIgnore50} onChange={(e) => set('tablebaseIgnore50', e.target.checked)} />
            <span>Ignore the 50-move rule</span>
          </label>
        </Rule>
      )}
    </section>
  );
}
