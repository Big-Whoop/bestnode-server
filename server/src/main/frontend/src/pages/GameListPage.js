import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, useGames, usePolled } from '@/lib/api';
import { formatTimeControl } from '@/lib/clock';
import { openingLabel } from '@/lib/openings';
import { navigate } from '@/lib/router';
import { TournamentRow } from '@/pages/TournamentListPage';
function open(event, id) {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) {
        return;
    }
    event.preventDefault();
    navigate(`/games/${encodeURIComponent(id)}`);
}
function Row({ game }) {
    const { header } = game;
    const state = game.status === 'running'
        ? `${game.toMove === 'black' ? 'Black' : 'White'} to move`
        : game.end?.interrupted
            ? game.end.continuedBy
                ? 'interrupted · continued'
                : 'interrupted'
            : `${game.end?.result ?? 'not counted'} · ${game.end?.termination ?? ''}`;
    return (_jsxs("a", { href: `/games/${encodeURIComponent(header.id)}`, onClick: (event) => open(event, header.id), className: "grid grid-cols-[1fr_auto] gap-x-4 gap-y-0.5 px-3 py-2 hover:bg-muted sm:grid-cols-[1fr_auto_auto_auto]", children: [_jsxs("span", { className: "min-w-0 truncate font-medium", children: [header.variant === 'chess960' && (_jsx("span", { className: "bg-muted text-muted-foreground mr-1.5 rounded px-1 align-[1px] text-[10px] font-semibold", title: "Chess960", children: "960" })), header.white.client, " ", _jsxs("span", { className: "text-muted-foreground font-normal", children: ["(", header.white.idName ?? header.white.engine, ")"] }), " \u2013", ' ', header.black.client, " ", _jsxs("span", { className: "text-muted-foreground font-normal", children: ["(", header.black.idName ?? header.black.engine, ")"] })] }), _jsx("span", { className: "text-muted-foreground text-right tabular-nums", children: formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs) }), _jsxs("span", { className: "text-muted-foreground tabular-nums sm:text-right", title: header.opening ? openingLabel(header.opening) : undefined, children: [header.opening?.name ? `${header.opening.name} · ` : '', game.moves, " moves"] }), _jsx("span", { className: "text-right", children: state })] }));
}
function Section({ title, games, empty }) {
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: title }), _jsx("span", { className: "text-muted-foreground text-sm", children: games.length })] }), games.length === 0 ? (_jsx(CardContent, { className: "text-muted-foreground text-sm", children: empty })) : (_jsx("div", { className: "divide-y divide-border text-sm", children: games.map((game) => (_jsx(Row, { game: game }, game.header.id))) }))] }));
}
/** Running games on top, then the finished ones; refreshed every 10 s. */
export function GameListPage() {
    const { running, finished, error } = useGames();
    const { data: tournaments } = usePolled(tournamentsApi.list, 10_000);
    const runningTournaments = (tournaments ?? []).filter((tournament) => tournament.status === 'running');
    return (_jsxs("div", { className: "flex flex-col gap-4", children: [error && _jsx("p", { className: "rounded-md bg-danger/10 px-3 py-2 text-sm text-danger", children: error }), runningTournaments.length > 0 && (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: "Running tournaments" }), _jsx("span", { className: "text-muted-foreground text-sm", children: runningTournaments.length })] }), _jsx("div", { className: "divide-y divide-border text-sm", children: runningTournaments.map((tournament) => (_jsx(TournamentRow, { tournament: tournament }, tournament.id))) })] })), _jsx(Section, { title: "Running", games: running, empty: "No game is running." }), _jsx(Section, { title: "Finished", games: finished, empty: "No game has finished yet." })] }));
}
