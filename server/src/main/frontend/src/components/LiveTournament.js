import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { FollowDialogs, FollowSelect, useFollow } from '@/components/Follow';
import { Link } from '@/components/Link';
import { RoundProgress } from '@/components/RoundProgress';
import { TournamentDetail } from '@/components/TournamentDetail';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { fetchGames, usePolled, useTournamentStream } from '@/lib/api';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { detailOf, partsOf, shortNames } from '@/lib/names';
import { gauntletText } from '@/lib/schedule';
import { formatPoints, liveGameOf } from '@/lib/tournamentState';
import { cn } from '@/lib/utils';
/** Name; format and time control; MultiPV and Ponder. */
function Title({ view }) {
    const { settings } = view;
    return (_jsxs("div", { className: "min-w-0 text-sm", children: [_jsx(Link, { href: `/tournaments/${encodeURIComponent(view.id)}`, className: "block truncate font-semibold hover:underline", title: settings.name, children: settings.name }), _jsxs("p", { className: "text-muted-foreground truncate text-xs", children: [gauntletText(view), settings.variant === 'chess960' ? ' · Chess960' : '', " \u00B7 ", formatTimeControl(settings.initialMs, settings.incrementMs)] }), _jsxs("p", { className: "text-muted-foreground truncate text-xs", children: ["MultiPV ", settings.multiPv, " \u00B7 Ponder ", settings.ponder ? 'on' : 'off'] })] }));
}
/** A game being played: its round label with a link to it, how long it runs, and both players with engine. */
function ActiveGame({ game, entry, engines, name, current, now, }) {
    const started = entry ? Date.parse(entry.header.startedAt) : null;
    const side = (color) => {
        const entrant = game[color] ?? '';
        const engine = entry?.header[color].idName ?? engines[entrant] ?? null;
        return (_jsxs("div", { className: "flex items-start gap-2", children: [_jsx("span", { className: cn('mt-1 inline-block h-3 w-3 shrink-0 rounded-full border border-border', color === 'white' ? 'bg-[var(--bar-white-background)]' : 'bg-[var(--bar-black-background)]') }), _jsxs("div", { className: "min-w-0", title: entrant, children: [_jsx("div", { className: "truncate font-medium", children: name(entrant) }), _jsx("div", { className: "text-muted-foreground truncate text-xs", children: detailOf(engine, partsOf(entrant).client) })] })] }));
    };
    return (_jsx(Card, { className: cn(game.gameId === current && 'ring-primary ring-1'), children: _jsxs(CardContent, { className: "flex flex-col gap-2 text-sm", children: [_jsxs("div", { children: [_jsxs("div", { className: "flex items-center justify-between gap-2", children: [_jsxs("span", { className: "tabular-nums", children: [game.round, ".", game.board, ".", game.game] }), _jsx(Link, { href: `/games/${encodeURIComponent(game.gameId)}`, className: "rounded bg-info-strong px-1.5 text-xs font-semibold text-info-foreground uppercase hover:bg-info-strong/85", children: "live" })] }), _jsx("div", { className: "text-muted-foreground font-mono text-xs tabular-nums", children: started != null ? formatDuration(now - started) : '–' })] }), side('white'), side('black')] }) }));
}
/** Place, name and points; the players of the game on screen are marked. Switching games is the rounds' job. */
function CompactStandings({ view, current }) {
    const { standings } = view.standings;
    const name = shortNames(standings.map((standing) => standing.entrant));
    if (standings.length === 0) {
        return _jsx("p", { className: "text-muted-foreground px-3 py-2 text-sm", children: "No standings yet." });
    }
    return (_jsx("ol", { className: "py-1 text-sm tabular-nums", children: standings.map((standing) => (_jsxs("li", { title: standing.entrant, className: cn('flex items-baseline gap-2 px-3 py-0.5', liveGameOf(view.games, standing.entrant) === current && 'bg-primary/15 font-semibold', standing.withdrawn && 'text-muted-foreground line-through'), children: [_jsx("span", { className: "text-muted-foreground w-6 shrink-0 text-right", children: standing.shared ? `${standing.place}=` : standing.place }), _jsx("span", { className: "min-w-0 flex-1 truncate", children: name(standing.entrant) }), _jsx("span", { className: "shrink-0 font-semibold", children: formatPoints(standing.points) })] }, standing.entrant))) }));
}
/**
 * The game's tournament, live, in one column, with the follow dropdown that switches to another game of it
 * once the game on screen has ended. Wide: the tournament's detail view. Compact: name, format, time
 * control, MultiPV and Ponder, and the follow dropdown; the progress by round (F11) with a button for the detail view; a box per game being
 * played, with its running time and both players (the way to another game); and the standings by place, name
 * and points.
 */
export function LiveTournament({ id, current, wide, onDetails, }) {
    const state = useTournamentStream(id);
    const view = state.view;
    const follow = useFollow(id, view, current);
    const { data: games } = usePolled(() => fetchGames('running'), wide ? null : 5_000, [wide]);
    const running = games ?? [];
    const [now, setNow] = useState(() => Date.now());
    useEffect(() => {
        if (wide) {
            return undefined;
        }
        const timer = window.setInterval(() => setNow(Date.now()), 1000);
        return () => window.clearInterval(timer);
    }, [wide]);
    if (!view) {
        return (_jsx(Card, { children: _jsx(CardContent, { className: "text-muted-foreground text-sm", children: state.error ?? 'Loading the tournament…' }) }));
    }
    const followSelect = (_jsxs(_Fragment, { children: [_jsx(FollowSelect, { view: view, current: current, follow: follow.follow, onChange: follow.choose }), _jsx(FollowDialogs, { control: follow, view: view })] }));
    if (wide) {
        return _jsx(TournamentDetail, { view: view, error: state.error, current: current, single: true, follow: followSelect });
    }
    const active = view.games.filter((game) => game.status === 'playing' && game.gameId);
    const engines = Object.fromEntries(view.entries.map((entry) => [entry.id, entry.engineIdName]));
    const name = shortNames(view.entries.map((entry) => entry.id));
    return (_jsxs("div", { className: "flex flex-col gap-3", children: [_jsx(Card, { children: _jsxs(CardContent, { className: "flex flex-col gap-2", children: [_jsx(Title, { view: view }), followSelect] }) }), _jsx(Card, { children: _jsx(CardContent, { className: "text-sm", children: view.games.length === 0 ? (_jsxs("div", { className: "flex items-center justify-between gap-2", children: [_jsx("span", { children: "No rounds yet" }), _jsx(Button, { variant: "outline", className: "h-7 px-2", onClick: onDetails, children: "Details" })] })) : (_jsx(RoundProgress, { view: view, action: _jsx(Button, { variant: "outline", className: "h-7 px-2", onClick: onDetails, children: "Details" }) })) }) }), active.map((game) => (_jsx(ActiveGame, { game: game, entry: running.find((candidate) => candidate.header.id === game.gameId), engines: engines, name: name, current: current, now: now }, game.gameId))), _jsx(Card, { children: _jsx(CompactStandings, { view: view, current: current }) })] }));
}
