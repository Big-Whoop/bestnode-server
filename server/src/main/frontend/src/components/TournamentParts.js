import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Link } from '@/components/Link';
import { Counts } from '@/components/RoundProgress';
import { StartPosition } from '@/components/StartPosition';
import { Card, CardHeader } from '@/components/ui/card';
import { chess960Label, numberOf } from '@/lib/chess960';
import { afterBook, openingLabel, openingShort, perPairing } from '@/lib/openings';
import { shortNames } from '@/lib/names';
import { cycleCount, cycleOf } from '@/lib/schedule';
import { gameResult, labelOf, progressOf, rounds } from '@/lib/tournamentState';
import { cn } from '@/lib/utils';
/**
 * A game of a round between two entries (byes are shown apart, see {@link Rounds}), a link to it once it runs;
 * `current` marks the game on screen, `name` shortens the entrants (the whole names are in the tooltip).
 */
export function GameRow({ game, current, name = (entrant) => entrant, position, }) {
    const label = labelOf(game);
    const players = `${name(game.white ?? '')} – ${name(game.black ?? '')}`;
    const full = `${game.white} – ${game.black}`;
    const content = (_jsxs(_Fragment, { children: [_jsx("span", { className: "text-muted-foreground w-12 tabular-nums", children: label }), _jsx("span", { className: "min-w-0 flex-1 truncate", title: full, children: players }), _jsx("span", { className: cn(game.status === 'playing' ? 'rounded bg-info-strong px-1.5 text-xs font-semibold text-info-foreground' : 'tabular-nums', game.status === 'interrupted' && 'text-danger'), title: game.status === 'interrupted' ? (game.resume?.reason ?? undefined) : undefined, children: game.status === 'playing' ? 'live' : gameResult(game) })] }));
    const row = game.gameId && (game.status === 'playing' || game.status === 'played' || game.status === 'interrupted') ? (_jsx(Link, { href: `/games/${encodeURIComponent(game.gameId)}`, className: cn('flex min-w-0 flex-1 items-center gap-3 px-3 py-1.5 hover:bg-muted', game.gameId === current && 'bg-primary/15 font-semibold'), children: content })) : (_jsx("div", { className: "flex min-w-0 flex-1 items-center gap-3 px-3 py-1.5", children: content }));
    return (_jsxs("div", { className: "flex", children: [row, position && _jsx("span", { className: "text-muted-foreground flex shrink-0 items-center pr-3 text-xs", children: position })] }));
}
/** Every round's games, linked, then who sits the round out; the PGN download once a game is played. */
export function Rounds({ view, current, single = false }) {
    if (view.games.length === 0) {
        return null;
    }
    const name = shortNames(view.entries.map((entry) => entry.id));
    const progress = progressOf(view);
    const gauntlet = view.settings.format === 'gauntlet';
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: "Rounds" }), view.games.some((game) => game.status === 'played') && (_jsx("a", { className: "text-xs underline", href: `/api/tournaments/${encodeURIComponent(view.id)}/pgn`, children: "PGN" }))] }), cyclesOf(view).map(({ cycle, rounds: inCycle }) => {
                const list = (_jsx("div", { className: cn('grid gap-x-4 text-sm', !single && 'sm:grid-cols-2'), children: inCycle.map(({ round, games, sittingOut }) => (_jsxs("div", { className: "py-1", children: [_jsxs("h3", { className: "text-muted-foreground flex justify-between px-3 text-xs font-semibold", children: [_jsxs("span", { children: ["Round ", round, !perPairing(view.settings) && _jsx(RoundStart, { settings: view.settings, games: games })] }), _jsx(Counts, { counts: progress.rounds.find((counts) => counts.round === round) ?? { completed: 0, running: 0, pending: 0 } })] }), games.map((game) => (_jsx(GameRow, { game: game, current: current, name: name, position: perPairing(view.settings) ? _jsx(PairingStart, { settings: view.settings, game: game }) : undefined }, labelOf(game)))), sittingOut.map((entrant) => (_jsxs("div", { className: "text-muted-foreground flex min-w-0 gap-3 px-3 py-1.5 italic", children: [_jsx("span", { className: "w-12 shrink-0" }), _jsxs("span", { className: "min-w-0 flex-1 truncate", title: `${entrant} sits this round out (${gauntlet ? 'no opponent in this round' : 'odd number of entries'})`, children: [name(entrant), " sits out"] })] }, entrant)))] }, round))) }));
                if (cycle == null) {
                    return _jsx("div", { children: list }, "all");
                }
                const counts = countsOf(progress.rounds.filter((counts) => inCycle.some((each) => each.round === counts.round)));
                return (_jsxs("details", { open: counts.running + counts.pending > 0, className: "border-t border-border", children: [_jsxs("summary", { className: "flex cursor-pointer justify-between px-3 py-1.5 text-xs font-semibold", children: [_jsxs("span", { children: ["Cycle ", cycle, " of ", cycleCount(view.settings)] }), _jsx(Counts, { counts: counts })] }), list] }, cycle));
            })] }));
    /** The rounds, by cycle when there is more than one (F17); `cycle` is null for a single cycle. */
    function cyclesOf(of) {
        const all = rounds(of.games, gauntlet ? of.entries.filter((entry) => entry.status === 'active').map((entry) => entry.id) : []);
        const perCycle = of.roundsPerCycle ?? 0;
        if (cycleCount(of.settings) <= 1 || perCycle === 0) {
            return [{ cycle: null, rounds: all }];
        }
        const byCycle = new Map();
        for (const round of all) {
            const cycle = cycleOf(round.round, perCycle);
            byCycle.set(cycle, [...(byCycle.get(cycle) ?? []), round]);
        }
        return [...byCycle.entries()].map(([cycle, list]) => ({ cycle: cycle, rounds: list }));
    }
}
function countsOf(list) {
    return list.reduce((sum, each) => ({ completed: sum.completed + each.completed, running: sum.running + each.running, pending: sum.pending + each.pending }), { completed: 0, running: 0, pending: 0 });
}
/** What follows "Round 3": the round's opening from a book (F19), or its Chess960 position (F14). */
function RoundStart({ settings, games }) {
    if (settings.openings) {
        const game = games.find((each) => each.opening);
        return _jsx(BookStart, { game: game ?? null, separator: " \u00B7 " });
    }
    return settings.variant === 'chess960' ? _jsx(RoundPosition, { fen: games.find((game) => game.startFen)?.startFen ?? null }) : null;
}
/** A pairing's own start position (F19): its opening from a book, its Chess960 number, or its FEN. */
function PairingStart({ settings, game }) {
    if (game.white == null || game.black == null) {
        return null;
    }
    if (settings.openings) {
        return _jsx(BookStart, { game: game.opening ? game : null, separator: "", short: true });
    }
    if (game.startFen == null) {
        return settings.variant === 'chess960' || settings.startFens.length > 0 ? (_jsx("span", { title: "Shown when the pairing's first game starts", children: settings.variant === 'chess960' ? 'drawn' : 'FEN' })) : null;
    }
    const n = settings.variant === 'chess960' ? numberOf(game.startFen) : null;
    return (_jsx(StartPosition, { fen: game.startFen, orientation: "white", label: n == null ? 'FEN' : `#${n}`, title: settings.variant === 'chess960' ? chess960Label(game.startFen) : 'Start position', bare: true }));
}
/** The opening of a round or pairing, opening the position after the book; "book" while it is secret (F19). */
function BookStart({ game, separator, short = false }) {
    if (game?.opening == null || game.startFen == null) {
        return (_jsxs("span", { title: "Taken from the book, shown when its first game starts", children: [separator, "book"] }));
    }
    const opening = game.opening;
    return (_jsxs(_Fragment, { children: [separator, _jsx(StartPosition, { fen: afterBook(game.startFen, opening), orientation: "white", label: short ? `#${opening.number}` : openingShort(opening), title: openingLabel(opening), bare: true })] }));
}
/** " · #12" after a round of a Chess960 tournament, opening its start position; "drawn" while it is secret (F14). */
function RoundPosition({ fen }) {
    if (fen == null) {
        return _jsx("span", { title: "Drawn at the start, shown when the round's first game starts", children: " \u00B7 drawn" });
    }
    const n = numberOf(fen);
    return (_jsxs(_Fragment, { children: [' · ', _jsx(StartPosition, { fen: fen, orientation: "white", label: n == null ? 'FEN' : `#${n}`, title: chess960Label(fen), bare: true })] }));
}
