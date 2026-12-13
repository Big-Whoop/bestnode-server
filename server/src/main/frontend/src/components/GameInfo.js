import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { StartPosition } from '@/components/StartPosition';
import { pliesOf, progress } from '@/lib/adjudication';
import { Switch } from '@/components/ui/switch';
import { ARROW_MODES } from '@/lib/arrows';
import { formatDuration, formatTimeControl } from '@/lib/clock';
import { chess960Label, numberOf } from '@/lib/chess960';
import { afterBook, openingLabel } from '@/lib/openings';
import { endReason, endText, gameDurationMs, isStandardStart, statusText } from '@/lib/gameState';
import { cn } from '@/lib/utils';
/**
 * The mode of a game: Standard, or FEN with its start position; Chess960 with its number, or "Chess960, FEN" from
 * another position such as a replacement game's (F14).
 */
function Mode({ fen, chess960, orientation }) {
    if (chess960) {
        const n = numberOf(fen);
        return (_jsxs("span", { children: [n == null ? 'Chess960, FEN' : `Chess960 #${n}`, " ", _jsx(StartPosition, { fen: fen, orientation: orientation, title: chess960Label(fen) })] }));
    }
    return isStandardStart(fen) ? ('Standard') : (_jsxs("span", { children: ["FEN ", _jsx(StartPosition, { fen: fen, orientation: orientation })] }));
}
/**
 * The game at a glance, on top of the middle column: mode (Standard, FEN or Chess960), status, time control, how long it
 * took or, counting, has taken, and why it ended; a game from a FEN can show its start position.
 * Below it the board's options side by side, small enough for the narrow column: the arrows (active player,
 * both or none) and Flip board, each with a small caption that says what it sets.
 */
export function GameInfo({ id, view, title, options, orientation, fens, ply, }) {
    const { header } = view;
    const running = view.status === 'running';
    const [now, setNow] = useState(() => Date.now());
    useEffect(() => {
        if (!running) {
            return undefined;
        }
        const timer = window.setInterval(() => setNow(Date.now()), 1000);
        return () => window.clearInterval(timer);
    }, [running]);
    const rules = adjudicationText(view, fens, ply);
    const duration = gameDurationMs(view, now);
    const status = statusText(view);
    const reason = running ? '' : endReason(view.end);
    const pgn = view.status === 'finished' && (view.end?.result || view.end?.interrupted);
    const rows = [
        { label: 'Mode', value: _jsx(Mode, { fen: header.startFen, chess960: header.variant === 'chess960', orientation: orientation }) },
        ...(header.opening
            ? [
                {
                    label: 'Opening',
                    value: (_jsxs("span", { "data-opening": true, children: [openingLabel(header.opening), ' ', !header.continues && (_jsx(StartPosition, { fen: afterBook(header.startFen, header.opening), orientation: orientation, title: openingLabel(header.opening) }))] })),
                },
            ]
            : []),
        {
            label: 'Status',
            value: (_jsxs("span", { className: "flex flex-wrap items-center gap-x-2", children: [_jsx("span", { className: cn('font-semibold', running && 'bg-info-strong text-info-foreground rounded px-1.5', view.end?.interrupted && 'text-danger'), children: status }), pgn && (_jsx("a", { className: "underline", href: `/api/games/${encodeURIComponent(id)}/pgn`, children: "PGN" }))] })),
            title: running ? undefined : endText(view.end),
        },
        { label: 'Time', value: formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs) },
        { label: 'Duration', value: _jsx("span", { className: "tabular-nums", children: duration == null ? '–' : formatDuration(duration) }) },
        ...(reason ? [{ label: 'Reason', value: reason, title: view.end?.reason ?? undefined }] : []),
        { label: 'Round', value: header.round },
    ];
    return (_jsxs("div", { className: "game-info @container bg-card text-card-foreground shrink-0 rounded-lg border border-border text-xs shadow-sm", children: [title && _jsx("div", { className: "border-b border-border px-2.5 py-1.5", children: title }), _jsxs("dl", { className: "grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 px-2.5 py-1.5 leading-5", children: [rows.map((row) => (_jsxs("div", { className: "contents", title: row.title, children: [_jsx("dt", { className: "text-muted-foreground", children: row.label }), _jsx("dd", { className: "min-w-0", children: row.value })] }, row.label))), rules && (_jsxs("div", { className: "col-span-2", title: rules.title, children: [_jsx("span", { className: "text-muted-foreground", children: rules.label }), " ", rules.value] }))] }), _jsxs("div", { className: "flex items-end justify-between gap-x-2 border-t border-border px-2.5 py-1.5 @[15rem]:justify-start @[15rem]:gap-x-6", children: [_jsxs("div", { className: "flex flex-col gap-0.5", children: [_jsx("span", { className: "text-muted-foreground text-[10px] leading-3", id: `${id}-arrows`, children: "Arrows" }), _jsx("div", { className: "flex rounded-md border border-border", role: "group", "aria-labelledby": `${id}-arrows`, children: ARROW_MODES.map((choice, index) => (_jsx("button", { type: "button", "aria-pressed": options.arrows === choice.mode, title: choice.title, onClick: () => options.setArrows(choice.mode), className: cn('px-1 leading-5', index > 0 && 'border-l border-border', options.arrows === choice.mode ? 'bg-primary text-primary-foreground' : 'hover:bg-muted'), children: choice.label }, choice.mode))) })] }), _jsxs("div", { className: "flex flex-col items-end gap-0.5 @[15rem]:items-start", children: [_jsx("span", { className: "text-muted-foreground text-[10px] leading-3", children: "Flip board" }), _jsx("span", { className: "flex h-[1.375rem] items-center", children: _jsx(Switch, { small: true, checked: options.flipped, onCheckedChange: options.setFlipped, label: "", ariaLabel: "Flip board" }) })] })] })] }));
}
/**
 * How far the adjudication rules (F15) have got in the position on screen, such as "Draw 5/8 · Win 2/3 (white) ·
 * Moves 61/200 · 50 moves 12/50"; without rules only the 50-move count, once it is above 0.
 */
function adjudicationText(view, fens, ply) {
    const rules = view.header.adjudication;
    const fen = fens[Math.min(ply, fens.length - 1)];
    if (fen == null) {
        return null;
    }
    const shown = progress(rules, pliesOf(view.moves.slice(0, ply), fens.slice(0, ply + 1)), fen);
    const fifty = shown.fifty > 0 ? `50 moves ${shown.fifty}/50` : null;
    if (!rules) {
        return fifty ? { label: '50 moves', value: _jsx("span", { className: "tabular-nums", children: `${shown.fifty}/50` }), title: 'Moves without a capture or pawn move' } : null;
    }
    const parts = [
        shown.draw ? `Draw ${shown.draw.count}/${shown.draw.of}` : null,
        shown.win ? `Win ${shown.win.count}/${shown.win.of}${shown.win.winner && shown.win.count > 0 ? ` (${shown.win.winner})` : ''}` : null,
        shown.moves ? `Moves ${shown.moves.number}/${shown.moves.of}` : null,
        fifty,
    ].filter(Boolean);
    return {
        label: 'Adjudication',
        // each count stays whole (no-break spaces) when the narrow column wraps the line between counts
        value: _jsx("span", { className: "tabular-nums", children: parts.map((part) => part.replaceAll(' ', '\u00a0')).join('\u00a0· ') }),
        title: 'How far each rule has got in the position on screen',
    };
}
