import { jsx as _jsx } from "react/jsx-runtime";
import { Chessground } from '@lichess-org/chessground';
import { useEffect, useRef } from 'react';
/** A board that only shows one position, as large as its host. */
export function StaticBoard({ fen, orientation }) {
    const element = useRef(null);
    const api = useRef(null);
    useEffect(() => {
        if (element.current) {
            api.current = Chessground(element.current, {
                fen,
                orientation,
                viewOnly: true,
                coordinates: true,
                animation: { enabled: false },
                drawable: { enabled: false, visible: false },
            });
        }
        return () => {
            api.current?.destroy();
            api.current = null;
        };
    }, [fen, orientation]);
    return (_jsx("div", { className: "board-host aspect-square w-full", children: _jsx("div", { ref: element, className: "h-full w-full" }) }));
}
