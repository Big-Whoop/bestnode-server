import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { progressOf } from '@/lib/tournamentState';
import { cycleOf, roundInCycle } from '@/lib/schedule';
import { cn } from '@/lib/utils';
/** The colours everyone knows (Peter, 2026-12-12): completed green, running blue, pending grey. */
export const STATE_TEXT = {
    completed: 'text-success',
    running: 'text-info',
    pending: 'text-muted-foreground',
};
const STATE_FILL = {
    completed: 'bg-success',
    running: 'bg-info-strong',
};
/** Above this many rounds the segments get too thin: one plain bar instead. */
const MOST_SEGMENTS = 40;
/** `(6 / 4 / 18)`, each number in its colour. */
export function Counts({ counts, className }) {
    return (_jsxs("span", { className: cn('tabular-nums', className), children: ["(", _jsx("span", { className: STATE_TEXT.completed, children: counts.completed }), " / ", _jsx("span", { className: STATE_TEXT.running, children: counts.running }), " /", ' ', _jsx("span", { className: STATE_TEXT.pending, children: counts.pending }), ")"] }));
}
function totalOf(counts) {
    return counts.completed + counts.running + counts.pending;
}
/** A part of the bar: completed from the left, then running, the rest grey. */
function Fill({ counts, title, outlined }) {
    const total = totalOf(counts);
    const share = (n) => (total === 0 ? 0 : (100 * n) / total);
    return (_jsxs("span", { className: cn('relative min-w-0 flex-1 overflow-hidden rounded-sm bg-track', outlined && 'outline-muted-foreground outline outline-1 outline-offset-1'), title: title, children: [_jsx("span", { className: cn('absolute inset-y-0 left-0', STATE_FILL.completed), style: { width: `${share(counts.completed)}%` } }), _jsx("span", { className: cn('absolute inset-y-0', STATE_FILL.running), style: { left: `${share(counts.completed)}%`, width: `${share(counts.running)}%` } })] }));
}
const titleOf = (round) => `Round ${round.round}: ${round.completed} / ${round.running} / ${round.pending}`;
/**
 * A tournament's progress (F11): the games completed, running and pending, of the released round in round by round
 * mode and of the whole tournament otherwise; a bar with one segment per round; the legend in the same colours,
 * with the optional action beside it.
 */
export function RoundProgress({ view, action }) {
    const progress = progressOf(view);
    if (progress.rounds.length === 0) {
        return null;
    }
    const { released } = progress;
    return (_jsxs("div", { className: "flex flex-col gap-1.5 text-sm", "data-testid": "round-progress", children: [_jsxs("span", { className: "whitespace-nowrap", children: [released
                        ? (view.settings.cycles ?? 1) > 1 && view.roundsPerCycle
                            ? `Cycle ${cycleOf(released.round, view.roundsPerCycle)}, round ${roundInCycle(released.round, view.roundsPerCycle)}, Games: `
                            : `Round ${released.round}, Games: `
                        : 'Games: ', _jsx(Counts, { counts: released ?? progress.total })] }), _jsx("div", { className: "flex h-2 gap-0.5", children: progress.rounds.length > MOST_SEGMENTS ? (_jsx(Fill, { counts: progress.total })) : (progress.rounds.map((round) => (_jsx(Fill, { counts: round, title: titleOf(round), outlined: released?.round === round.round }, round.round)))) }), _jsxs("div", { className: "flex flex-wrap items-center justify-between gap-2", children: [_jsxs("span", { className: "text-xs whitespace-nowrap", children: ["(", _jsx("span", { className: STATE_TEXT.completed, children: "completed" }), " / ", _jsx("span", { className: STATE_TEXT.running, children: "running" }), " /", ' ', _jsx("span", { className: STATE_TEXT.pending, children: "pending" }), ")"] }), action] })] }));
}
