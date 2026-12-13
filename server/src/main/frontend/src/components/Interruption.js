import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Link } from '@/components/Link';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, tournamentsApi, usePolled } from '@/lib/api';
import { moveNumber } from '@/lib/positions';
/** The time of day of an instant, as hours and minutes. */
function timeOfDay(instant) {
    return new Date(instant).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}
/**
 * What a game page says about absences and interruptions: a side whose client is away, while the game goes on and
 * only its clock decides (F12); a game the server interrupted with where it stopped and the replacement game (F06);
 * a replacement game with the game it continues. Nothing for any other game.
 */
export function GameInterruption({ id, view }) {
    const away = view.status === 'running' ? (view.away ?? []) : [];
    const interrupted = view.status === 'finished' && view.end?.interrupted === true;
    const continues = view.header.continues;
    const tournamentId = view.header.tournamentId;
    // The replacement game: stored once it ended, else the running game that continues this one.
    const lookUp = interrupted && !view.end?.continuedBy;
    const { data: running } = usePolled(() => (lookUp ? fetchGames('running') : Promise.resolve([])), lookUp ? 10_000 : null, [lookUp]);
    const { data: tournament, error } = usePolled(() => (lookUp && tournamentId ? tournamentsApi.get(tournamentId) : Promise.resolve(null)), lookUp && tournamentId ? 10_000 : null, [lookUp, tournamentId]);
    if (away.length === 0 && !interrupted && !continues) {
        return null;
    }
    const replacement = view.end?.continuedBy ?? running?.find((game) => game.header.continues === id)?.header.id ?? null;
    const pairing = tournament?.games.find((game) => game.gameId === id);
    const continuesSoon = tournament?.status === 'running' && pairing?.status === 'interrupted';
    const stoppedAt = moveNumber(view.header.startFen, view.moves.length);
    return (_jsx(Card, { className: "shrink-0", children: _jsxs(CardContent, { className: "flex flex-col gap-1 text-sm", children: [away.map((side) => (_jsxs("p", { className: "font-medium text-danger", children: [side.color === 'white' ? 'White' : 'Black', "'s client is away since ", timeOfDay(side.since), " \u00B7 its clock runs when it is to move"] }, side.color))), interrupted && (_jsxs("p", { className: "font-medium", children: ["Interrupted at move ", stoppedAt.number, view.end?.reason ? `: ${view.end.reason}` : ''] })), interrupted && replacement && (_jsxs("p", { children: ["Continued in", ' ', _jsx(Link, { className: "underline", href: `/games/${encodeURIComponent(replacement)}`, children: "the replacement game" })] })), interrupted && !replacement && continuesSoon && (_jsx("p", { className: "text-muted-foreground", children: "Continues as soon as both clients can play." })), interrupted && !replacement && pairing?.status === 'forfeit' && (_jsx("p", { className: "text-muted-foreground", children: "Not continued: scored as a forfeit." })), error && _jsx("p", { className: "text-xs text-danger", children: error }), continues && (_jsxs("p", { children: ["Continues", ' ', _jsx(Link, { className: "underline", href: `/games/${encodeURIComponent(continues)}`, children: "the interrupted game" })] }))] }) }));
}
