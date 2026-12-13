import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useRef } from 'react';
import { moveNumber } from '@/lib/positions';
import { formatScore } from '@/lib/score';
import { cn } from '@/lib/utils';
/**
 * The moves in SAN; a click shows the position after the move. Detailed with each mover's score and depth,
 * compact as a narrow strip of move pairs. Book moves (F19) stand in the muted colour, marked "book".
 */
export function MoveList({ moves, startFen, shownPly, onSelect, compact = false, }) {
    const active = useRef(null);
    useEffect(() => {
        active.current?.scrollIntoView({ block: 'nearest' });
    }, [shownPly]);
    if (moves.length === 0) {
        return _jsx("p", { className: "text-muted-foreground text-sm", children: "No moves yet." });
    }
    return (_jsx("div", { className: cn('grid gap-y-0.5 text-sm', compact ? 'grid-cols-[auto_1fr_1fr] gap-x-1' : 'grid-cols-[auto_1fr_1fr] gap-x-2'), children: moves.map((move, index) => {
            const { number, color } = moveNumber(startFen, index);
            const best = move.analysis?.lines[0];
            const cells = [];
            if (color === 'white' || index === 0) {
                cells.push(_jsxs("span", { className: "text-muted-foreground text-right tabular-nums", children: [number, "."] }, `n${move.ply}`));
                if (color === 'black') {
                    cells.push(_jsx("span", {}, "gap"));
                }
            }
            cells.push(_jsxs("button", { ref: move.ply === shownPly ? active : undefined, type: "button", onClick: () => onSelect(move.ply), title: move.book ? 'Book move' : undefined, "data-book": move.book ? '' : undefined, className: cn('flex min-w-0 items-baseline justify-between gap-1 rounded px-1 text-left whitespace-nowrap hover:bg-muted', 
                // a book move (F19): played by the server from the opening, without a clock or a score
                move.book && 'text-muted-foreground italic', move.ply === shownPly && 'bg-primary/15 font-semibold'), children: [_jsx("span", { children: move.san }), move.book && !compact && _jsx("span", { className: "text-muted-foreground text-xs", children: "book" }), best && !move.book && !compact && (_jsxs("span", { className: "text-muted-foreground text-xs tabular-nums", children: [formatScore(best.score, move.analysis.color), best.depth != null && `/${best.depth}`] }))] }, move.ply));
            return cells;
        }) }));
}
