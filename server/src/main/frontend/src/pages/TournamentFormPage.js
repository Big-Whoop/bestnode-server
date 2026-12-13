import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { Field, input, Redirect } from '@/components/Form';
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { booksApi, RequestFailed, tournamentsApi, usePolled } from '@/lib/api';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
import { choosableBooks, emptyForm, engineLack, formField, lackLabel, formOf, MAX_CYCLES, MAX_GAMES, preset, settingsOf, slotLacks, } from '@/lib/tournamentForm';
import { sizeText, totalGames } from '@/lib/schedule';
import { cn } from '@/lib/utils';
/**
 * Creates a tournament, changes one (`id`), or creates one with the settings of another (`from`: a clone, whose
 * entries are made anew).
 */
export function TournamentFormPage({ id, from }) {
    const [form, setForm] = useState(emptyForm);
    const [loaded, setLoaded] = useState(id == null && from == null);
    const [problems, setProblems] = useState({});
    const [failure, setFailure] = useState(null);
    const [busy, setBusy] = useState(false);
    const { account, loaded: sessionLoaded } = useSession();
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
            .catch((error) => setFailure(error.message));
        // The clone keeps only the signed-in user's engines, so it waits for the session.
    }, [id, from, account?.username]);
    const set = (key, value) => setForm((previous) => ({ ...previous, [key]: value }));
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
        }
        catch (error) {
            if (error instanceof RequestFailed && formField(error.failure.field)) {
                setProblems({ [formField(error.failure.field)]: error.failure.reason });
            }
            else {
                setFailure(error.message);
            }
        }
        finally {
            setBusy(false);
        }
    };
    if (sessionLoaded && !account) {
        return _jsx(Redirect, { to: `/sign-in?next=${encodeURIComponent(window.location.pathname)}` });
    }
    if (!loaded) {
        return _jsx("p", { className: "text-muted-foreground p-4 text-sm", children: failure ?? 'Loading the tournament…' });
    }
    return (_jsxs(Card, { className: "mx-auto max-w-2xl", children: [_jsx(CardHeader, { children: _jsxs("div", { children: [_jsx(Link, { href: id ?? from ? `/tournaments/${encodeURIComponent((id ?? from))}` : '/tournaments', className: "text-muted-foreground text-xs hover:underline", children: "\u2190 Back" }), _jsx("h1", { className: "font-semibold", children: id ? 'Change the tournament' : from ? 'Clone the tournament' : 'New tournament' })] }) }), _jsx(CardContent, { children: _jsxs("form", { className: "grid gap-4 sm:grid-cols-2", onSubmit: (event) => {
                        event.preventDefault();
                        void submit();
                    }, children: [_jsx("div", { className: "sm:col-span-2", children: _jsx(Field, { label: "Name", problem: problems.name, children: _jsx("input", { className: input, value: form.name, maxLength: 80, onChange: (e) => set('name', e.target.value) }) }) }), _jsx(Field, { label: "Format", hint: form.format === 'gauntlet'
                                ? 'Challengers play every other engine; the other engines do not play each other.'
                                : 'Everyone plays everyone.', children: _jsxs("select", { className: input, value: form.format, onChange: (e) => {
                                    const format = e.target.value;
                                    // Once, when Gauntlet is chosen: game pairs, each position with both colours (F17).
                                    setForm((previous) => ({
                                        ...previous,
                                        format,
                                        gamesPerEncounter: format === 'gauntlet' && previous.format !== 'gauntlet' ? 2 : previous.gamesPerEncounter,
                                    }));
                                }, children: [_jsx("option", { value: "round-robin", children: "Round robin" }), _jsx("option", { value: "gauntlet", children: "Gauntlet" })] }) }), _jsx(Field, { label: "Games per encounter", hint: form.variant === 'chess960' || form.source === 'book'
                                ? '2 games per encounter play every position with both colours.'
                                : 'With 2, the second game swaps the colours from the same position.', children: _jsxs("select", { className: input, value: form.gamesPerEncounter, onChange: (e) => set('gamesPerEncounter', Number(e.target.value)), children: [_jsx("option", { value: 1, children: "1" }), _jsx("option", { value: 2, children: "2 (colours swapped, same position)" })] }) }), _jsx(Field, { label: "Cycles", problem: problems.cycles, hint: "How often the whole schedule is played; every second cycle swaps the colours", children: _jsx("input", { className: input, type: "number", min: 1, max: MAX_CYCLES, value: form.cycles, onChange: (e) => set('cycles', e.target.value) }) }), _jsx(Field, { label: "Variant", hint: "Chess960: the back rank in one of 960 arrangements; engines need UCI_Chess960", children: _jsxs("select", { className: input, value: form.variant, onChange: (e) => {
                                    const variant = e.target.value;
                                    // Once, when Chess960 is chosen: 2 games per encounter play every position with both colours.
                                    setForm((previous) => ({
                                        ...previous,
                                        variant,
                                        gamesPerEncounter: variant === 'chess960' && previous.variant !== 'chess960' ? 2 : previous.gamesPerEncounter,
                                        // a book is of one variant (F19)
                                        book: variant === previous.variant ? previous.book : '',
                                    }));
                                }, children: [_jsx("option", { value: "standard", children: "Standard" }), _jsx("option", { value: "chess960", children: "Chess960" })] }) }), _jsx(Field, { label: "Rounds", hint: "Round by round: a round starts when every game of the round before has ended. Available opponents: a game starts as soon as both engines are free.", children: _jsxs("select", { className: input, value: form.roundMode, onChange: (e) => set('roundMode', e.target.value), children: [_jsx("option", { value: "round-by-round", children: "Round by round" }), _jsx("option", { value: "available-opponents", children: "Available opponents" })] }) }), _jsxs("div", { className: "grid grid-cols-2 gap-2", children: [_jsx(Field, { label: "Time (s)", problem: problems.seconds, children: _jsx("input", { className: input, inputMode: "decimal", value: form.seconds, onChange: (e) => set('seconds', e.target.value) }) }), _jsx(Field, { label: "Increment (ms)", problem: problems.incrementMs, children: _jsx("input", { className: input, inputMode: "numeric", value: form.incrementMs, onChange: (e) => set('incrementMs', e.target.value) }) })] }), _jsx(Field, { label: "MultiPV", problem: problems.multiPv, hint: "Lines each engine searches, 1 to 8", children: _jsx("input", { className: input, type: "number", min: 1, max: 8, value: form.multiPv, onChange: (e) => set('multiPv', e.target.value) }) }), _jsxs("label", { className: "flex items-center gap-2 self-end pb-2 text-sm", children: [_jsx("input", { type: "checkbox", checked: form.ponder, onChange: (e) => set('ponder', e.target.checked) }), _jsx("span", { className: "font-medium", children: "Ponder" })] }), _jsx(Field, { label: "Wait for followers", hint: "How long a game waits before its first move for the spectators following into it", children: _jsxs("select", { className: input, value: form.followWaitSeconds, onChange: (e) => set('followWaitSeconds', Number(e.target.value)), children: [_jsx("option", { value: 0, children: "Off" }), [10, 15, 20, 25, 30].map((seconds) => (_jsxs("option", { value: seconds, children: [seconds, " s"] }, seconds)))] }) }), _jsx("div", { className: "sm:col-span-2", children: _jsx(AdjudicationSection, { form: form, problems: problems, set: set, onPreset: (which) => setForm((previous) => preset(previous, which)) }) }), _jsx(Field, { label: "Who may watch", hint: "The tournament, its games and their streams", children: _jsxs("select", { className: input, value: form.visibility, onChange: (e) => set('visibility', e.target.value), children: [_jsx("option", { value: "public", children: "Everyone" }), _jsx("option", { value: "users", children: "Signed-in users" }), _jsx("option", { value: "participants", children: "Participants only" })] }) }), _jsx(Field, { label: "Open slots", problem: problems.openSlots, hint: form.format === 'gauntlet'
                                ? 'Any signed-in user may fill one, with one engine, in the field; 0 keeps the tournament private for players'
                                : 'Any signed-in user may fill one, with one engine; 0 keeps the tournament private for players', children: _jsx("input", { className: input, type: "number", min: 0, max: 64, value: form.openSlots, onChange: (e) => set('openSlots', e.target.value) }) }), _jsxs("div", { className: "sm:col-span-2", children: [_jsx(Slots, { form: form, clients: clients ?? [], problem: problems.slots, onChange: (slots) => set('slots', slots) }), _jsx(Size, { form: form })] }), _jsx("div", { className: "sm:col-span-2", children: _jsx(Positions, { form: form, books: books ?? [], problems: problems, set: set, setForm: setForm }) }), failure && _jsx("p", { className: "text-sm text-danger sm:col-span-2", children: failure }), _jsx("div", { className: "flex gap-2 sm:col-span-2", children: _jsx(Button, { type: "submit", disabled: busy, children: id ? 'Save' : 'Create' }) })] }) })] }));
}
/** The schedule's size as the slots and settings stand (F17), in red over the limit. */
function Size({ form }) {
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
    return (_jsxs("p", { className: cn('mt-2 text-xs', total > MAX_GAMES ? 'text-danger' : 'text-muted-foreground'), "data-size": true, children: [sizeText(settings), total > MAX_GAMES ? `, more than the ${MAX_GAMES} a tournament may have` : ''] }));
}
/** The slots section: the owner's own engines and invited users, each one entry; open slots are only a number. */
function Slots({ form, clients, problem, onChange, }) {
    const [user, setUser] = useState('');
    const [suggestions, setSuggestions] = useState([]);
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
    const engines = clients.flatMap((client) => client.engines.map((engine) => ({ client: client.name, engine: engine.name, lack: engineLack(engine, form) })));
    const lacks = slotLacks(form, clients);
    const free = engines.filter((candidate) => !slots.some((slot) => slot.engine?.client === candidate.client && slot.engine.engine === candidate.engine));
    const addUser = () => {
        const name = user.trim().toLowerCase();
        if (name) {
            onChange([...slots, { user: name }]);
            setUser('');
        }
    };
    return (_jsxs("fieldset", { className: "flex flex-col gap-2 text-sm", children: [_jsx("legend", { className: "mb-1 font-medium", children: "Slots" }), _jsx("p", { className: "text-muted-foreground text-xs", children: "Each slot is one entry: one of your engines, entered at once, or a user who fills it with one of theirs. Empty slots are dropped at the start." }), _jsxs("div", { className: "divide-y divide-border rounded-md border border-border", children: [slots.length === 0 && _jsx("p", { className: "text-muted-foreground px-2 py-1.5 text-xs", children: "No slot yet." }), slots.map((slot, index) => (_jsxs("div", { className: "flex items-center gap-2 px-2 py-1", children: [_jsx("span", { className: "text-muted-foreground w-14 text-xs", children: slot.engine ? 'engine' : 'user' }), _jsxs("span", { className: "flex min-w-0 flex-1 flex-col", children: [_jsx("span", { className: "truncate", children: slot.engine ? `${slot.engine.client}/${slot.engine.engine}` : slot.user }), slot.engine && lacks.has(`${slot.engine.client}/${slot.engine.engine}`) && (_jsx("span", { className: "text-xs text-danger", children: lacks.get(`${slot.engine.client}/${slot.engine.engine}`) }))] }), form.format === 'gauntlet' && (_jsxs("label", { className: "flex items-center gap-1.5 text-xs", title: "A challenger plays every engine of the field", children: [_jsx("input", { type: "checkbox", checked: slot.challenger === true, onChange: (e) => onChange(slots.map((other, at) => (at === index ? { ...other, challenger: e.target.checked || undefined } : other))) }), "Challenger"] })), _jsx(Button, { type: "button", variant: "ghost", onClick: () => onChange(slots.filter((_, other) => other !== index)), children: "Remove" })] }, slot.id ?? `new-${index}`)))] }), problem && _jsx("span", { className: "text-xs text-danger", children: problem }), _jsxs("div", { className: "grid gap-2 sm:grid-cols-2", children: [_jsx("div", { className: "flex gap-2", children: _jsxs("select", { className: input, value: "", disabled: free.length === 0, onChange: (e) => {
                                const picked = free[Number(e.target.value)];
                                if (picked) {
                                    onChange([...slots, { engine: { client: picked.client, engine: picked.engine } }]);
                                }
                            }, children: [_jsx("option", { value: "", children: free.length === 0 ? 'No connected engine of yours left' : 'Add one of my engines…' }), free.map((candidate, index) => (_jsxs("option", { value: index, disabled: candidate.lack != null, title: candidate.lack ?? undefined, children: [candidate.client, "/", candidate.engine, candidate.lack ? ` (${lackLabel(candidate.lack)})` : ''] }, `${candidate.client}/${candidate.engine}`)))] }) }), _jsxs("div", { className: "flex gap-2", children: [_jsx("input", { className: input, list: "bestnode-usernames", placeholder: "Add a user\u2026", value: user, onChange: (e) => setUser(e.target.value), onKeyDown: (e) => {
                                    if (e.key === 'Enter') {
                                        e.preventDefault();
                                        addUser();
                                    }
                                } }), _jsx("datalist", { id: "bestnode-usernames", children: suggestions.map((name) => (_jsx("option", { value: name }, name))) }), _jsx(Button, { type: "button", variant: "outline", onClick: addUser, disabled: !user.trim(), children: "Add" })] })] })] }));
}
/**
 * Where start positions come from: the start position, FENs or Chess960 positions, or an opening book (F19); and
 * whether all boards of a round share one or each pairing has its own.
 */
function Positions({ form, books, problems, set, setForm, }) {
    const choosable = choosableBooks(books, form.variant);
    const chosen = choosable.find((book) => book.id === form.book);
    return (_jsxs("section", { className: "flex flex-col gap-2", "data-section": "positions", children: [_jsxs("div", { className: "grid gap-2 sm:grid-cols-2", children: [_jsx(Field, { label: "Start positions from", children: _jsxs("select", { className: input, value: form.source, onChange: (e) => {
                                const source = e.target.value;
                                // Once, when a book is chosen: 2 games per encounter play every opening with both colours.
                                setForm((previous) => ({
                                    ...previous,
                                    source,
                                    gamesPerEncounter: source === 'book' && previous.source !== 'book' ? 2 : previous.gamesPerEncounter,
                                }));
                            }, children: [_jsx("option", { value: "positions", children: form.variant === 'chess960' ? 'Chess960 positions or FENs' : 'Start position or FENs' }), _jsx("option", { value: "book", children: "Opening book" })] }) }), _jsx(Field, { label: "Positions", hint: form.positionsPer === 'encounter' ? 'Each pairing gets its own position, played with both colours with 2 games per encounter.' : 'All boards of a round play the same position.', children: _jsxs("select", { className: input, value: form.positionsPer, onChange: (e) => set('positionsPer', e.target.value), children: [_jsx("option", { value: "round", children: "Per round (all boards the same)" }), _jsx("option", { value: "encounter", children: "Per pairing" })] }) })] }), form.source === 'positions' ? (_jsx(Field, { label: form.variant === 'chess960' ? 'Chess960 positions' : 'Start positions', problem: problems.startFens, hint: form.variant === 'chess960'
                    ? `Numbers 0–959, separated by commas or one per line; or one FEN per line; empty: one drawn per ${form.positionsPer === 'encounter' ? 'pairing' : 'round'} at the start`
                    : `One FEN per line, used ${form.positionsPer === 'encounter' ? 'pairing by pairing' : 'round by round'}; empty for the standard position`, children: _jsx("textarea", { className: `${input} h-24 py-1 font-mono text-xs`, value: form.startFens, onChange: (e) => set('startFens', e.target.value) }) })) : (_jsxs("div", { className: "grid gap-2 rounded-md border border-border p-2 sm:grid-cols-3", children: [_jsx("div", { className: "sm:col-span-3", children: _jsx(Field, { label: "Opening book", problem: problems.book, hint: choosable.length === 0 ? (_jsxs(_Fragment, { children: ["No ", form.variant === 'chess960' ? 'Chess960 ' : '', "book yet: ", _jsx(Link, { href: "/opening-books", className: "underline", children: "upload one" })] })) : chosen ? (`${chosen.openings} openings · ${chosen.format.toUpperCase()}${chosen.mine ? '' : ` · shared by ${chosen.owner}`}`) : undefined, children: _jsxs("select", { className: input, value: form.book, onChange: (e) => set('book', e.target.value), children: [_jsx("option", { value: "", children: "Choose a book\u2026" }), choosable.map((book) => (_jsxs("option", { value: book.id, children: [book.name, " (", book.openings, ")", book.mine ? '' : ' · shared'] }, book.id)))] }) }) }), _jsx(Field, { label: "Order", children: _jsxs("select", { className: input, value: form.bookOrder, onChange: (e) => set('bookOrder', e.target.value), children: [_jsx("option", { value: "sequential", children: "In order" }), _jsx("option", { value: "random", children: "Random" })] }) }), form.bookOrder === 'sequential' ? (_jsx(Field, { label: "From line", problem: problems.bookStart, children: _jsx("input", { className: input, inputMode: "numeric", value: form.bookStart, onChange: (e) => set('bookStart', e.target.value) }) })) : (_jsx("span", {})), chosen?.format !== 'epd' ? (_jsx(Field, { label: "At most plies", problem: problems.bookPlies, hint: "Of each PGN line; empty for the whole line", children: _jsx("input", { className: input, inputMode: "numeric", value: form.bookPlies, onChange: (e) => set('bookPlies', e.target.value) }) })) : (_jsx("span", {})), _jsx("p", { className: "text-muted-foreground text-xs sm:col-span-3", children: form.gamesPerEncounter === 2
                            ? 'Two games per encounter play every opening with both colours.'
                            : 'One game per encounter plays each opening with one colour; a second cycle plays it with the other.' })] }))] }));
}
/** One rule of the adjudication section: a switch and, while it is on, its fields. */
function Rule({ label, on, onChange, children }) {
    return (_jsxs("div", { className: "flex flex-col gap-2 rounded-md border border-border p-2", children: [_jsxs("label", { className: "flex items-center gap-2 text-sm", children: [_jsx("input", { type: "checkbox", checked: on, onChange: (e) => onChange(e.target.checked) }), _jsx("span", { className: "font-medium", children: label })] }), on && _jsx("div", { className: "grid grid-cols-2 gap-2 sm:grid-cols-4", children: children })] }));
}
/** The adjudication rules (F15): draw rule, win rule and move limit, with the Fishtest and TCEC presets. */
function AdjudicationSection({ form, problems, set, onPreset, }) {
    return (_jsxs("section", { className: "flex flex-col gap-2", "data-section": "adjudication", children: [_jsxs("div", { className: "flex flex-wrap items-center gap-2", children: [_jsx("span", { className: "text-sm font-medium", children: "Adjudication" }), _jsx("span", { className: "text-muted-foreground text-xs", children: "ends decided games early, from the engines' own scores" }), _jsxs("span", { className: "ml-auto flex gap-2", children: [_jsx(Button, { type: "button", variant: "outline", className: "h-7 px-2", onClick: () => onPreset('fishtest'), children: "Fishtest" }), _jsx(Button, { type: "button", variant: "outline", className: "h-7 px-2", onClick: () => onPreset('tcec'), children: "TCEC" })] })] }), _jsxs(Rule, { label: "Draw rule: both engines see a level position", on: form.drawOn, onChange: (on) => set('drawOn', on), children: [_jsx(Field, { label: "From move", problem: problems.drawFromMove, children: _jsx("input", { className: input, inputMode: "numeric", value: form.drawFromMove, onChange: (e) => set('drawFromMove', e.target.value) }) }), _jsx(Field, { label: "For moves", problem: problems.drawMoves, children: _jsx("input", { className: input, inputMode: "numeric", value: form.drawMoves, onChange: (e) => set('drawMoves', e.target.value) }) }), _jsx(Field, { label: "Within \u00B1 (pawns)", problem: problems.drawWithin, children: _jsx("input", { className: input, inputMode: "decimal", value: form.drawWithin, onChange: (e) => set('drawWithin', e.target.value) }) }), _jsxs("label", { className: "flex items-center gap-2 self-end pb-2 text-sm", title: "No capture and no pawn move during those moves (TCEC)", children: [_jsx("input", { type: "checkbox", checked: form.drawQuietOnly, onChange: (e) => set('drawQuietOnly', e.target.checked) }), _jsx("span", { children: "Quiet moves only" })] })] }), _jsxs(Rule, { label: "Win rule: an engine sees itself clearly lost", on: form.winOn, onChange: (on) => set('winOn', on), children: [_jsx(Field, { label: "For moves", problem: problems.winMoves, children: _jsx("input", { className: input, inputMode: "numeric", value: form.winMoves, onChange: (e) => set('winMoves', e.target.value) }) }), _jsx(Field, { label: "Behind by (pawns)", problem: problems.winMargin, children: _jsx("input", { className: input, inputMode: "decimal", value: form.winMargin, onChange: (e) => set('winMargin', e.target.value) }) }), _jsxs("label", { className: "col-span-2 flex items-center gap-2 self-end pb-2 text-sm", title: "The winning engine must see itself as far ahead", children: [_jsx("input", { type: "checkbox", checked: form.winBothAgree, onChange: (e) => set('winBothAgree', e.target.checked) }), _jsx("span", { children: "Both engines must agree" })] })] }), _jsx(Rule, { label: "Move limit: a draw after a number of moves", on: form.limitOn, onChange: (on) => set('limitOn', on), children: _jsx(Field, { label: "Moves", problem: problems.maxMoves, children: _jsx("input", { className: input, inputMode: "numeric", value: form.maxMoves, onChange: (e) => set('maxMoves', e.target.value) }) }) })] }));
}
