import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Button } from '@/components/ui/button';
/**
 * Under the move list: to the start, a move back, a move on, to the last move; while stepping through, back to
 * the live game (or the last move of a finished one).
 */
export function MoveNavigation({ ply, last, follows, running, select, }) {
    const step = 'h-8 min-w-0 flex-1 px-1.5 font-mono';
    return (_jsxs("div", { className: "flex shrink-0 gap-1", children: [_jsx(Button, { variant: "outline", className: step, onClick: () => select(0), disabled: ply === 0, "aria-label": "first move", title: "Start (Home)", children: "|\u2039" }), _jsx(Button, { variant: "outline", className: step, onClick: () => select(ply - 1), disabled: ply === 0, "aria-label": "previous move", title: "Back (\u2190)", children: "\u2039" }), _jsx(Button, { variant: "outline", className: step, onClick: () => select(ply + 1), disabled: ply >= last, "aria-label": "next move", title: "On (\u2192)", children: "\u203A" }), _jsx(Button, { variant: "outline", className: step, onClick: () => select(null), disabled: ply >= last, "aria-label": "last move", title: "Last move (End)", children: "\u203A|" }), !follows && running && (_jsx(Button, { className: "h-8 shrink-0 px-2", onClick: () => select(null), children: "Live" }))] }));
}
