import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useState } from 'react';
import { Link } from '@/components/Link';
import { RoundProgress } from '@/components/RoundProgress';
import { Rounds } from '@/components/TournamentParts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, usePolled } from '@/lib/api';
import { rulesText } from '@/lib/adjudication';
import { positionsText } from '@/lib/chess960';
import { openingsText, positionsPerText } from '@/lib/openings';
import { formatTimeControl } from '@/lib/clock';
import { crossCell, gauntletText, inverted } from '@/lib/schedule';
import { navigate } from '@/lib/router';
import { detailOf, partsOf, shortNames } from '@/lib/names';
import { manages, useSession } from '@/lib/session';
import { allowedActions, emptySlotsOf, formatPoints, limitsText, userOf, wayIn, whyNotEnter } from '@/lib/tournamentState';
import { cn } from '@/lib/utils';
/** Settings stored before F11 have no round mode: they play with available opponents. */
export const ROUND_MODES = { 'round-by-round': 'Round by round', 'available-opponents': 'Available opponents' };
function since(iso) {
    if (!iso) {
        return '';
    }
    return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
}
export const VISIBILITIES = {
    public: 'Everyone may watch',
    users: 'Signed-in users may watch',
    participants: 'Participants may watch',
};
function slotsText(listed, open) {
    const parts = [listed > 0 ? `${listed} slot${listed === 1 ? '' : 's'}` : null, open > 0 ? `${open} open` : null].filter(Boolean);
    return parts.length === 0 ? 'no slots' : parts.join(' + ');
}
export function Settings({ view }) {
    const { settings } = view;
    const items = [
        gauntletText(view),
        settings.variant === 'chess960' ? 'Chess960' : null,
        ROUND_MODES[settings.roundMode ?? 'available-opponents'],
        formatTimeControl(settings.initialMs, settings.incrementMs),
        `MultiPV ${settings.multiPv}`,
        settings.ponder ? 'Ponder on' : 'Ponder off',
        (settings.followWaitSeconds ?? 20) === 0 ? 'No wait for followers' : `Waits ${settings.followWaitSeconds ?? 20} s for followers`,
        VISIBILITIES[settings.visibility ?? 'public'],
        slotsText(settings.slots.length, settings.openSlots ?? 0),
        view.owner ? `by ${view.owner}` : null,
        settings.openings ? openingsText(settings.openings) : positionsText(settings),
        positionsPerText(settings),
    ].filter(Boolean);
    const rules = rulesText(settings.adjudication);
    return (_jsxs(_Fragment, { children: [_jsx("p", { className: "text-muted-foreground text-xs", children: items.join(' · ') }), rules.map((rule) => (_jsx("p", { className: "text-muted-foreground text-xs", "data-rule": true, children: rule }, rule)))] }));
}
/** Entries in standings order once there are standings, in entry order before; `entrant` is `<client>/<engine>`. */
export function entryRows(view) {
    const { standings } = view.standings;
    if (standings.length === 0) {
        return view.entries.map((entry) => ({ entry, standing: null, entrant: entry.id }));
    }
    const rows = standings.map((standing) => ({
        entry: view.entries.find((entry) => entry.id === standing.entrant) ?? null,
        standing,
        entrant: standing.entrant,
    }));
    for (const entry of view.entries) {
        if (!standings.some((standing) => standing.entrant === entry.id)) {
            rows.push({ entry, standing: null, entrant: entry.id });
        }
    }
    return rows;
}
/**
 * Entries and standings in one list: place, the entry with connection, engine and absence or withdrawal,
 * points, Sonneborn-Berger, wins, games and (where the list is wide enough) the crosstable, and the entry's actions.
 */
function EntryStandings({ view, act, current, liveLinks, }) {
    const { account } = useSession();
    const owner = manages(account, view.owner);
    const actions = allowedActions(view.status, view.entries.length);
    const mayLeave = (entry) => owner || (account != null && userOf(entry.client) === account.username);
    const { crosstable } = view.standings;
    const rows = entryRows(view);
    const scored = view.standings.standings.length > 0;
    const name = shortNames(rows.map((row) => row.entrant));
    const gauntlet = view.settings.format === 'gauntlet';
    // the columns: every entry in a round robin; in a gauntlet the challengers, whom the field's rows are scored against
    const columns = crosstable.map((row) => row.entrant);
    const resultsOf = (entrant, column) => {
        if (!gauntlet) {
            return crosstable.find((row) => row.entrant === entrant)?.results[column] ?? [];
        }
        const challenger = crosstable.find((row) => row.entrant === column);
        if (crosstable.some((row) => row.entrant === entrant) || !challenger) {
            return null;
        }
        return inverted(challenger.results[entrant] ?? []);
    };
    const width = 6 + (scored ? 1 : 0) + columns.length;
    return (_jsxs(Card, { className: "@container", children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: scored ? 'Standings' : 'Entries' }), _jsxs("span", { className: "text-muted-foreground text-sm", children: [view.entries.filter((entry) => entry.status === 'active').length, " entries"] })] }), rows.length === 0 && _jsx(CardContent, { className: "text-muted-foreground text-sm", children: "No entry yet." }), rows.length > 0 && (_jsx("div", { className: "overflow-x-auto", children: _jsxs("table", { className: "w-full text-sm tabular-nums", children: [scored && (_jsx("thead", { className: "text-muted-foreground text-xs whitespace-nowrap", children: _jsxs("tr", { className: "border-b border-border", children: [_jsx("th", { className: "px-3 py-1 text-left", children: "#" }), _jsx("th", { className: "px-2 py-1 text-left", children: "Entry" }), _jsx("th", { className: "px-2 py-1 text-right", children: "Pts" }), _jsx("th", { className: "hidden px-2 py-1 text-right @xl:table-cell", title: "Sonneborn-Berger", children: "SB" }), _jsx("th", { className: "px-2 py-1 text-right", children: "Wins" }), _jsx("th", { className: "px-2 py-1 text-right", children: "Games" }), _jsx("th", { className: "hidden px-2 py-1 text-right @xl:table-cell", title: "Points in per cent of the games", children: "%" }), columns.map((column, index) => (_jsx("th", { className: "hidden px-2 py-1 text-center @3xl:table-cell", title: column, children: gauntlet ? name(column) : index + 1 }, column))), _jsx("th", { className: "hidden @xl:table-cell" })] }) })), _jsx("tbody", { children: rows.map(({ entry, standing, entrant }, at) => {
                                const playing = view.games.find((game) => game.status === 'playing' && game.gameId && (game.white === entrant || game.black === entrant));
                                const buttons = (_jsxs(_Fragment, { children: [entry && actions.includes('remove') && mayLeave(entry) && (_jsx(Button, { variant: "ghost", onClick: () => act(() => tournamentsApi.leave(view.id, entry)), children: "Remove" })), entry && actions.includes('withdraw') && entry.status === 'active' && mayLeave(entry) && (_jsx(Button, { variant: "ghost", onClick: () => act(() => tournamentsApi.leave(view.id, entry), `Withdraw ${entry.id}? Its remaining games are lost.`), children: "Withdraw" }))] }));
                                const group = standing?.group;
                                const heading = gauntlet && scored && group && rows[at - 1]?.standing?.group !== group ? (_jsx("tr", { className: "border-b border-border bg-muted/50", children: _jsx("td", { colSpan: width, className: "text-muted-foreground px-3 py-1 text-xs font-semibold", children: group === 'challenger' ? 'Challengers' : 'Field' }) }, `group-${group}`)) : null;
                                return [
                                    heading,
                                    _jsxs("tr", { className: cn('border-b border-border last:border-0', playing && playing.gameId === current && 'bg-primary/10'), children: [_jsx("td", { className: "px-3 py-1.5 align-top whitespace-nowrap", children: standing ? (standing.shared ? `${standing.place}=` : standing.place) : entry?.number ?? '' }), _jsxs("td", { className: "min-w-32 px-2 py-1.5", children: [_jsxs("div", { className: "flex items-center gap-2", children: [_jsx("span", { className: `h-2 w-2 shrink-0 rounded-full ${entry?.connected ? 'bg-success' : 'bg-muted-foreground'}`, title: entry?.connected ? 'connected' : 'not connected' }), _jsx("span", { className: cn('font-medium', standing?.withdrawn && 'text-muted-foreground line-through'), title: entrant, children: name(entrant) }), playing && liveLinks && (_jsx(Link, { href: `/games/${encodeURIComponent(playing.gameId)}`, className: "rounded bg-info-strong px-1.5 text-[10px] font-semibold text-info-foreground uppercase", children: "live" }))] }), _jsxs("div", { className: "text-muted-foreground text-xs", children: [detailOf(entry?.engineIdName, entry?.client ?? partsOf(entrant).client), entry?.absentSince && _jsxs("span", { className: "ml-2 text-warning", children: ["away since ", since(entry.absentSince)] }), entry?.status === 'withdrawn' && (_jsxs("span", { className: "ml-2 text-danger", children: ["withdrawn: ", entry.withdrawnReason] }))] }), _jsx("div", { className: "-ml-3 @xl:hidden [&_button]:h-7 [&_button]:text-xs", children: buttons })] }), scored && (_jsxs(_Fragment, { children: [_jsx("td", { className: "px-2 py-1.5 text-right align-top font-semibold", children: standing ? formatPoints(standing.points) : '' }), _jsx("td", { className: "hidden px-2 py-1.5 text-right align-top @xl:table-cell", children: standing?.sonnebornBerger.toFixed(2) ?? '' }), _jsx("td", { className: "px-2 py-1.5 text-right align-top", children: standing?.wins ?? '' }), _jsx("td", { className: "px-2 py-1.5 text-right align-top", children: standing?.played ?? '' }), _jsx("td", { className: "hidden px-2 py-1.5 text-right align-top @xl:table-cell", children: standing && standing.played > 0 ? `${Math.round(standing.percentage ?? 0)}%` : '' }), columns.map((column) => {
                                                        const results = column === entrant ? null : resultsOf(entrant, column);
                                                        const cell = results ? crossCell(results) : null;
                                                        return (_jsxs("td", { className: "hidden px-2 py-1.5 text-center align-top whitespace-nowrap @3xl:table-cell", children: [column === entrant ? _jsx("span", { className: "text-muted-foreground", children: "\u00D7" }) : cell?.text, cell?.detail && _jsx("div", { className: "text-xs text-muted-foreground", children: cell.detail })] }, column));
                                                    })] })), _jsx("td", { className: "hidden px-2 py-1 text-right align-top @xl:table-cell", children: buttons })] }, entrant),
                                ];
                            }) })] }) }))] }));
}
/** The signed-in user's own engines, each with Enter (a slot of theirs or an open slot) or Ask, or why not. */
function Enter({ view, act }) {
    const { account } = useSession();
    const { data: clients } = usePolled(tournamentsApi.clients, 5_000, [view.id, account?.username]);
    const way = wayIn(view, account);
    const asked = (client, engine) => view.requests.some((request) => request.client === client && request.engine === engine);
    const candidates = (clients ?? [])
        .map((client) => ({
        client,
        engines: client.engines.filter((engine) => !view.entries.some((entry) => entry.id === `${client.name}/${engine.name}`)),
    }))
        .filter(({ client, engines }) => engines.length > 0 || client.engines.length === 0);
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: way.kind === 'ask' ? 'Ask for another slot' : 'Enter an engine' }), way.kind === 'enter' && (_jsx("span", { className: "text-muted-foreground text-xs", children: way.slot === 'open' ? 'into an open slot' : 'into your slot' }))] }), way.kind === 'none' && _jsxs(CardContent, { className: "text-muted-foreground text-sm", children: ["You cannot enter: ", way.reason, "."] }), way.kind === 'ask' && (_jsx(CardContent, { className: "text-muted-foreground text-xs", children: "You have a slot already. The owner accepts or declines a request; requests still open at the start are declined." })), way.kind !== 'none' && candidates.length === 0 && (_jsxs(CardContent, { className: "text-muted-foreground text-sm", children: ["No engine of yours is connected. Start a client and approve it on your ", _jsx(Link, { href: "/account", className: "underline", children: "account page" }), "."] })), way.kind !== 'none' && (_jsx("div", { className: "divide-y divide-border text-sm", children: candidates.map(({ client, engines }) => (_jsxs("div", { className: "px-3 py-2", children: [_jsxs("div", { className: "flex flex-wrap items-baseline gap-x-3", children: [_jsx("span", { className: "font-medium", children: client.name }), _jsx("span", { className: "text-muted-foreground text-xs", children: !client.connected ? 'not connected' : client.engines.length === 0 ? 'has not reported its engines yet' : limitsText(client.limits) })] }), engines.map((engine) => {
                            const reason = whyNotEnter(client, engine, view) ?? (asked(client.name, engine.name) ? 'asked' : null);
                            return (_jsxs("div", { className: "flex flex-wrap items-center gap-x-3 gap-y-1 py-1 pl-4", children: [_jsx("span", { children: engine.name }), _jsx("span", { className: "text-muted-foreground", children: engine.idName ?? '' }), _jsx("span", { className: "flex-1" }), reason ? (_jsx("span", { className: "text-muted-foreground text-xs", children: reason })) : way.kind === 'enter' ? (_jsx(Button, { variant: "outline", onClick: () => act(() => tournamentsApi.enter(view.id, way.slot, client.name, engine.name)), children: "Enter" })) : (_jsx(Button, { variant: "outline", onClick: () => act(() => tournamentsApi.request(view.id, client.name, engine.name)), children: "Ask" }))] }, engine.name));
                        })] }, client.name))) }))] }));
}
/** The open requests: all of them with Accept and Decline for the owner, a user's own with Take back. */
function Requests({ view, act }) {
    const { account } = useSession();
    const owner = manages(account, view.owner);
    const shown = owner ? view.requests : view.requests.filter((request) => request.user === account?.username);
    if (shown.length === 0 || view.status !== 'registering') {
        return null;
    }
    return (_jsxs(Card, { children: [_jsxs(CardHeader, { children: [_jsx("h2", { className: "font-semibold", children: owner ? 'Requested slots' : 'Your requests' }), _jsx("span", { className: "text-muted-foreground text-sm", children: shown.length })] }), _jsx("div", { className: "divide-y divide-border text-sm", children: shown.map((request) => (_jsxs("div", { className: "flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2", children: [_jsx("span", { className: "font-medium", children: request.user }), _jsxs("span", { children: [request.client, "/", request.engine] }), _jsx("span", { className: "flex-1" }), owner ? (_jsxs(_Fragment, { children: [_jsx(Button, { variant: "outline", onClick: () => act(() => tournamentsApi.accept(view.id, request.id)), children: "Accept" }), _jsx(Button, { variant: "ghost", onClick: () => act(() => tournamentsApi.decline(view.id, request.id)), children: "Decline" })] })) : (_jsxs(_Fragment, { children: [_jsx("span", { className: "text-muted-foreground text-xs", children: "pending" }), _jsx(Button, { variant: "ghost", onClick: () => act(() => tournamentsApi.takeBack(view.id, request.id)), children: "Take back" })] }))] }, request.id))) })] }));
}
/**
 * A tournament's detail view: name, settings, status and actions; entries and standings in one list; entering
 * a client while it registers; the rounds. The tournament page shows it, and the game page in its wide
 * tournament column (`single`: one column, rounds first and the only way to another game, `current` marks the
 * game on screen, `follow` the follow dropdown).
 */
export function TournamentDetail({ view, error, current, single = false, follow, }) {
    const [failure, setFailure] = useState(null);
    const id = view.id;
    const act = (run, confirmation) => {
        if (confirmation && !window.confirm(confirmation)) {
            return;
        }
        setFailure(null);
        run().catch((problem) => setFailure(problem.message));
    };
    const { account } = useSession();
    const owner = manages(account, view.owner);
    const actions = allowedActions(view.status, view.entries.length).filter((action) => owner || action === 'enter' || action === 'remove' || action === 'withdraw');
    const invitations = account && !account.yolo && view.status === 'registering' ? emptySlotsOf(view, account.username) : [];
    return (_jsxs("div", { className: cn('flex flex-col', single ? 'gap-3' : 'gap-4'), children: [_jsxs(Card, { children: [_jsxs(CardHeader, { className: "flex-wrap", children: [_jsxs("div", { className: "min-w-0", children: [_jsx(Link, { href: "/tournaments", className: "text-muted-foreground text-xs hover:underline", children: "\u2190 All tournaments" }), _jsx("h1", { className: "truncate text-lg font-semibold", children: view.settings.name }), _jsx(Settings, { view: view })] }), _jsxs("div", { className: "flex flex-wrap items-center gap-2", children: [_jsx("span", { className: cn('inline-flex h-8 items-center text-sm font-semibold', view.status === 'running' && 'rounded-md bg-info-strong px-2 text-info-foreground'), children: view.status }), actions.includes('edit') && (_jsx(Button, { variant: "outline", onClick: () => navigate(`/tournaments/${encodeURIComponent(id)}/edit`), children: "Edit" })), account && (_jsx(Button, { variant: "outline", title: "A new tournament of yours with these settings; entries are made anew", onClick: () => navigate(`/tournaments/${encodeURIComponent(id)}/clone`), children: "Clone" })), actions.includes('delete') && (_jsx(Button, { variant: "outline", onClick: () => act(async () => {
                                            await tournamentsApi.remove(id);
                                            navigate('/tournaments');
                                        }, `Delete ${view.settings.name}?`), children: "Delete" })), actions.includes('start') && _jsx(Button, { onClick: () => act(() => tournamentsApi.start(id)), children: "Start" }), actions.includes('cancel') && (_jsx(Button, { variant: "outline", onClick: () => act(() => tournamentsApi.cancel(id), `Cancel ${view.settings.name}? Running games are stopped and not counted.`), children: "Cancel" })), follow] })] }), view.status !== 'registering' && view.games.length > 0 && (_jsx(CardContent, { children: _jsx(RoundProgress, { view: view }) })), (failure || error) && (_jsx(CardContent, { className: "text-sm text-danger", children: failure ?? error })), view.status === 'registering' && view.entries.length < 2 && owner && (_jsx(CardContent, { className: "text-muted-foreground text-sm", children: "The tournament can start with two entries." })), invitations.length > 0 && (_jsxs(CardContent, { className: "flex flex-wrap items-center gap-3 bg-info-strong/10 text-sm", children: [_jsxs("span", { children: [view.owner ?? 'The owner', " invites you to ", invitations.length === 1 ? 'a slot' : `${invitations.length} slots`, ": enter one of your engines below."] }), _jsx(Button, { variant: "ghost", onClick: () => act(() => tournamentsApi.declineInvitation(id), 'Decline the invitation? Your empty slots are removed.'), children: "Decline" })] }))] }), single && _jsx(Rounds, { view: view, current: current, single: true }), _jsx(EntryStandings, { view: view, act: act, current: current, liveLinks: !single }), _jsx(Requests, { view: view, act: act }), actions.includes('enter') && account && !(owner && wayIn(view, account).kind === 'none') && _jsx(Enter, { view: view, act: act }), !single && _jsx(Rounds, { view: view, current: current })] }));
}
