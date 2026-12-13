import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { Chessground } from '@lichess-org/chessground';
import { useEffect, useRef } from 'react';
import { ARROW_COLORS, geometry } from '@/lib/arrows';
/** A board that only shows: no moves by hand, arrows from the analysis drawn over it. */
export function Board({ fen, orientation, turn, check, lastMove, arrows, }) {
    const element = useRef(null);
    const api = useRef(null);
    const config = {
        fen,
        orientation,
        turnColor: turn,
        check: check ? turn : false,
        lastMove: lastMove,
        viewOnly: true,
        coordinates: true,
        animation: { enabled: true, duration: 150 },
        drawable: { enabled: false, visible: false },
    };
    useEffect(() => {
        if (element.current && !api.current) {
            api.current = Chessground(element.current, config);
        }
        return () => {
            api.current?.destroy();
            api.current = null;
        };
        // The board is created once; later changes go through set().
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, []);
    useEffect(() => {
        api.current?.set(config);
    });
    return (_jsxs("div", { className: "board-host relative aspect-square w-full", children: [_jsx("div", { ref: element, className: "h-full w-full" }), _jsx("svg", { className: "pointer-events-none absolute inset-0 z-[3] h-full w-full", viewBox: "0 0 8 8", "aria-label": "analysis arrows", children: arrows.map((arrow, index) => {
                    const g = geometry(arrow, orientation);
                    const color = ARROW_COLORS[arrow.kind];
                    return (_jsxs("g", { opacity: g.opacity, "data-kind": arrow.kind, children: [_jsx("line", { x1: g.x1, y1: g.y1, x2: g.x2, y2: g.y2, style: { stroke: color }, strokeWidth: g.strokeWidth }), _jsx("polygon", { points: g.head, style: { fill: color, stroke: color }, strokeWidth: g.strokeWidth, strokeLinejoin: "miter" })] }, `${index}-${arrow.orig}${arrow.dest}`));
                }) })] }));
}
