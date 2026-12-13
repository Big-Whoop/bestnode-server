import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useRef, useState } from 'react';
import { StaticBoard } from '@/components/StaticBoard';
import { cn } from '@/lib/utils';
/**
 * "(view)" behind the mode of a game from a FEN: opens the start position in a dialog, as a board three times the
 * size the miniature had, its FEN below with a copy symbol that shows when the FEN is on the clipboard, and an ×
 * to close it at the top right (Escape closes it too).
 */
export function StartPosition({ fen, orientation, label = 'view', title = 'Start position', bare = false, }) {
    const dialog = useRef(null);
    const [copied, setCopied] = useState(null);
    const [open, setOpen] = useState(false);
    const copy = () => {
        // The clipboard is there only in a secure context (https or localhost); the FEN stays selectable without it.
        if (!navigator.clipboard) {
            setCopied('failed');
            return;
        }
        navigator.clipboard.writeText(fen).then(() => setCopied('yes'), () => setCopied('failed'));
    };
    return (_jsxs(_Fragment, { children: [_jsxs("span", { className: "whitespace-nowrap", children: [!bare && '(', _jsx("button", { type: "button", className: "text-info underline-offset-2 hover:underline", onClick: () => {
                            setOpen(true);
                            setCopied(null);
                            dialog.current?.showModal();
                        }, children: label }), !bare && ')'] }), _jsx("dialog", { ref: dialog, className: "bg-card text-card-foreground m-auto max-w-[90vw] rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70", onClose: () => setOpen(false), "aria-label": title, children: _jsxs("div", { className: "flex w-[min(18rem,calc(90vw-1.5rem))] flex-col gap-2 p-3", children: [_jsxs("div", { className: "flex items-center justify-between", children: [_jsx("h2", { className: "text-sm font-semibold", children: title }), _jsx("button", { type: "button", className: "text-muted-foreground hover:bg-muted hover:text-foreground -mr-1 rounded px-1.5 text-lg leading-6", onClick: () => dialog.current?.close(), "aria-label": "Close", title: "Close", children: "\u00D7" })] }), open && _jsx(StaticBoard, { fen: fen, orientation: orientation }), _jsxs("div", { className: "flex items-start gap-1.5", children: [_jsx("p", { className: "min-w-0 flex-1 font-mono text-[11px] leading-4 break-all select-all", children: fen }), _jsxs("button", { type: "button", onClick: copy, className: cn('hover:bg-muted flex shrink-0 items-center gap-1 rounded px-1 text-xs', copied === 'yes' ? 'text-success' : copied === 'failed' ? 'text-danger' : 'text-muted-foreground hover:text-foreground'), "aria-label": "Copy FEN", title: "Copy FEN", children: [copied === 'yes' ? _jsx(CheckIcon, {}) : _jsx(CopyIcon, {}), copied === 'yes' ? 'Copied' : copied === 'failed' ? 'Copy failed' : null] })] })] }) })] }));
}
function CopyIcon() {
    return (_jsxs("svg", { viewBox: "0 0 16 16", className: "h-4 w-4", fill: "none", stroke: "currentColor", strokeWidth: "1.5", "aria-hidden": "true", children: [_jsx("rect", { x: "5.5", y: "5.5", width: "8", height: "8.5", rx: "1.5" }), _jsx("path", { d: "M10.5 3.5v-.5a1.5 1.5 0 0 0-1.5-1.5H4A1.5 1.5 0 0 0 2.5 3v6A1.5 1.5 0 0 0 4 10.5h.5" })] }));
}
function CheckIcon() {
    return (_jsx("svg", { viewBox: "0 0 16 16", className: "h-4 w-4", fill: "none", stroke: "currentColor", strokeWidth: "1.75", "aria-hidden": "true", children: _jsx("path", { d: "M3 8.5l3 3 7-7" }) }));
}
