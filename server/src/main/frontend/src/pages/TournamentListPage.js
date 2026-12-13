import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Link } from '@/components/Link';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, usePolled } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { openingsText } from '@/lib/openings';
import { scheduleText } from '@/lib/schedule';
import { shortNames } from '@/lib/names';
import { navigate } from '@/lib/router';
import { useSession } from '@/lib/session';
export function TournamentRow({ tournament }) {
    const { settings } = tournament;
    return (_jsxs(Link, { href: `/tournaments/${encodeURIComponent(tournament.id)}`, className: "grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5 px-3 py-2 hover:bg-muted sm:grid-cols-[1fr_auto_auto_auto]", children: [_jsx("span", { className: "min-w-0 truncate font-medium", children: settings.name }), _jsx("span", { className: "text-muted-foreground text-right tabular-nums", children: formatTimeControl(settings.initialMs, settings.incrementMs) }), _jsxs("span", { className: "text-muted-foreground", children: [scheduleText(settings, (tournament.challengers ?? []).map(shortNames(tournament.challengers ?? [])), tournament.entries - (tournament.challengers ?? []).length), settings.variant === 'chess960' ? ' · Chess960' : '', " \u00B7 MultiPV ", settings.multiPv, settings.openings ? ` · ${openingsText(settings.openings)}` : '', settings.ponder ? ' · Ponder' : '', settings.visibility && settings.visibility !== 'public' ? ` · ${settings.visibility} only` : '', settings.openSlots > 0 ? ` · ${settings.openSlots} open` : '', tournament.owner ? ` · by ${tournament.owner}` : ''] }), _jsxs("span", { className: "text-right tabular-nums", children: [tournament.entries, " entries", tournament.status !== 'registering' && ` · ${tournament.gamesPlayed}/${tournament.games} games`] })] }));
}
function Section({ title, tournaments }) {
    if (tournaments.length === 0) {
        return null;
    }
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: title }), _jsx("span", { className: "text-muted-foreground text-sm", children: tournaments.length })] }), _jsx("div", { className: "divide-y divide-border text-sm", children: tournaments.map((tournament) => (_jsx(TournamentRow, { tournament: tournament }, tournament.id))) })] }));
}
const SECTIONS = [
    ['running', 'Running'],
    ['registering', 'Open for entries'],
    ['finished', 'Finished'],
    ['cancelled', 'Cancelled'],
];
/** Every tournament by status; refreshed every 10 s. */
export function TournamentListPage() {
    const { account } = useSession();
    const { data, error } = usePolled(tournamentsApi.list, 10_000, [account?.username]);
    const tournaments = data ?? [];
    const invitations = tournaments.filter((t) => t.invited && t.status === 'registering');
    return (_jsxs("div", { className: "flex flex-col gap-4", children: [_jsxs("div", { className: "flex items-center justify-between", children: [_jsx("h1", { className: "text-lg font-semibold", children: "Tournaments" }), account && _jsx(Button, { onClick: () => navigate('/tournaments/new'), children: "New tournament" })] }), error && _jsx("p", { className: "rounded-md bg-danger/10 px-3 py-2 text-sm text-danger", children: error }), data && tournaments.length === 0 && (_jsx(Card, { children: _jsx(CardContent, { className: "text-muted-foreground text-sm", children: "No tournament yet." }) })), _jsx(Section, { title: "Invitations", tournaments: invitations }), SECTIONS.map(([status, title]) => (_jsx(Section, { title: title, tournaments: tournaments.filter((t) => t.status === status) }, status)))] }));
}
