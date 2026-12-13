import { Fragment as _Fragment, jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useMemo, useRef, useState } from 'react';
import { Board } from '@/components/Board';
import { EvalGraph } from '@/components/EvalGraph';
import { GameInfo } from '@/components/GameInfo';
import { GameInterruption } from '@/components/Interruption';
import { LiveTournament } from '@/components/LiveTournament';
import { MoveList } from '@/components/MoveList';
import { MoveNavigation } from '@/components/MoveNavigation';
import { FoldSwitch, PanelSwitch } from '@/components/PanelSwitch';
import { EngineLines, linesHeight, PlayerBar } from '@/components/PlayerBar';
import { Card, CardContent } from '@/components/ui/card';
import { useGameStream } from '@/lib/api';
import { arrowOptions, arrows, storedArrowMode } from '@/lib/arrows';
import { following, lineRows, lineSlots, panelAnalysis, scoreChart, shownAnalysis, shownPly, shownPonder } from '@/lib/gameState';
import { positions } from '@/lib/positions';
import { entrantOf, shortNames } from '@/lib/names';
import { navigate } from '@/lib/router';
import { useKeptScroll } from '@/lib/useKeptScroll';
import { useMediaQuery } from '@/lib/useToggle';
/** Desktop windows too narrow for a wide middle or tournament column beside the bars (index.css). */
const FOLDED = '(min-width: 1024px) and (max-width: 1439.98px)';
/**
 * One game. The board as large as the window allows, with the players' bars side by side above it (White left,
 * Black right, the clocks in the middle, the engines' numbers between) and each engine's lines side by side
 * below it. Beside it, as high as board and bars, the middle column and the live tournament, one compact and
 * one wide, swapped by a bar between them and by stepping back. The middle column has the game's info box with
 * the board's options on top, then the moves with the buttons to step through them and the evaluation graph:
 * compact a short move list and the graph turned upright, wide the full move list and the graph lying.
 */
export function GamePage({ id }) {
    const [state, select] = useGameStream(id);
    const [orientation, setOrientation] = useState('white');
    const [arrowMode, setArrowMode] = useState(() => storedArrowMode(window.localStorage.getItem('bestnode.arrowMode'), window.localStorage.getItem('bestnode.arrows'), window.localStorage.getItem('bestnode.reply')));
    const chooseArrows = (mode) => {
        window.localStorage.setItem('bestnode.arrowMode', mode);
        setArrowMode(mode);
    };
    const [wide, setWide] = useState('tournament');
    const view = state.view;
    const large = useMediaQuery('(min-width: 1024px)');
    const folded = useMediaQuery(FOLDED);
    const [fold, setFold] = useState('middle');
    const boardColumn = useRef(null);
    const [stackHeight, setStackHeight] = useState(null);
    // The middle and the tournament column are as high as the players' bars and the board between them.
    useEffect(() => {
        const element = boardColumn.current;
        if (!element) {
            return undefined;
        }
        const observer = new ResizeObserver(() => setStackHeight(element.getBoundingClientRect().height));
        observer.observe(element);
        return () => observer.disconnect();
    }, [view != null]);
    const all = useMemo(() => (view ? positions(view.header.startFen, view.moves.map((move) => move.uci)) : []), [view?.header.startFen, view?.moves]);
    const fens = useMemo(() => all.map((position) => position.fen), [all]);
    const chart = useMemo(() => (view ? scoreChart(view) : null), [view?.moves]);
    const ply = shownPly(state);
    const follows = following(state);
    // Stepping back shows the moves wide, back to live the tournament; the switch bar swaps them by hand.
    useEffect(() => {
        setWide(follows ? 'tournament' : 'moves');
    }, [follows]);
    useEffect(() => {
        const onKey = (event) => {
            // Not while typing, nor behind the start position's dialog.
            if (event.target instanceof HTMLInputElement || document.querySelector('dialog[open]') || !view) {
                return;
            }
            const keys = {
                ArrowLeft: ply - 1,
                ArrowRight: ply + 1,
                Home: 0,
                End: null,
            };
            if (event.key in keys) {
                event.preventDefault();
                select(keys[event.key]);
            }
        };
        window.addEventListener('keydown', onKey);
        return () => window.removeEventListener('keydown', onKey);
    }, [ply, view, select]);
    // The tournament column keeps its scroll position when another game of the tournament is opened from it.
    const tournamentColumn = useKeptScroll(view?.header.tournamentId ? `${view.header.tournamentId}.${wide}` : null);
    if (!view) {
        return (_jsx("p", { className: "text-muted-foreground p-4 text-sm", children: state.error ?? 'Loading the game…' }));
    }
    const position = all[Math.min(ply, all.length - 1)];
    const shown = arrows(shownAnalysis(state), arrowOptions(arrowMode));
    const { header } = view;
    const shortName = shortNames([entrantOf(header.white), entrantOf(header.black)]);
    const nameOf = (color) => shortName(entrantOf(header[color]));
    const tournamentId = header.tournamentId;
    const shownWide = tournamentId ? wide : 'moves';
    const foldedHere = folded && tournamentId != null;
    const middleWide = !large || (foldedHere ? fold === 'right' : shownWide === 'moves');
    const tournamentWide = foldedHere ? fold === 'left' : shownWide === 'tournament';
    const title = !tournamentId && (_jsxs("div", { className: "min-w-0", children: [_jsx("button", { type: "button", className: "text-muted-foreground hover:underline", onClick: () => navigate('/'), children: "\u2190 All games" }), _jsxs("h1", { className: "truncate text-sm font-semibold", children: [nameOf('white'), " \u2013 ", nameOf('black')] })] }));
    const slots = lineSlots(view);
    const bar = (color) => (_jsx(PlayerBar, { color: color, competitor: header[color], name: nameOf(color), clocks: view.clocks, clocksAt: state.clocksAt, analysis: panelAnalysis(state, color), ponder: shownPonder(state, color) }));
    const engine = (color) => (_jsx(EngineLines, { color: color, analysis: panelAnalysis(state, color), ponder: shownPonder(state, color), startFen: header.startFen, slots: slots }));
    const moveList = (_jsx(MoveList, { moves: view.moves, startFen: header.startFen, shownPly: ply, onSelect: (target) => select(target), compact: !middleWide }));
    const navigation = (_jsx(MoveNavigation, { ply: ply, last: view.moves.length, follows: follows, running: view.status === 'running', select: select }));
    return (_jsxs("div", { className: "game-layout grid gap-3", "data-wide": shownWide, "data-fold": foldedHere ? fold : undefined, "data-tournament": tournamentId ? 'yes' : 'no', style: {
            '--lines-h': linesHeight(lineRows(slots)),
            ...(stackHeight ? { '--stack-h': `${stackHeight}px` } : {}),
        }, children: [_jsxs("div", { ref: boardColumn, className: "board-column @container mx-auto flex w-full min-w-0 flex-col gap-2", children: [_jsxs("div", { className: "flex flex-col gap-2 @[30rem]:flex-row", children: [bar('white'), bar('black')] }), _jsx(Board, { fen: position.fen, orientation: orientation, turn: position.turn, check: position.check, lastMove: position.lastMove, arrows: shown }), _jsxs("div", { className: "flex flex-col gap-2 @[30rem]:flex-row", children: [engine('white'), engine('black')] })] }), _jsxs("div", { className: "game-middle flex min-w-0 flex-col gap-2", children: [_jsx(GameInfo, { id: id, view: view, title: title, orientation: orientation, fens: fens, ply: ply, options: {
                            arrows: arrowMode,
                            flipped: orientation === 'black',
                            setArrows: chooseArrows,
                            setFlipped: (on) => setOrientation(on ? 'black' : 'white'),
                        } }), state.error && _jsx("p", { className: "text-danger text-sm", children: state.error }), _jsx(GameInterruption, { id: id, view: view }), middleWide ? (_jsxs(_Fragment, { children: [_jsx(Card, { className: "game-moves-list min-h-24 flex-1 overflow-y-auto", children: _jsx(CardContent, { children: moveList }) }), navigation, _jsx(Card, { className: "shrink-0", children: _jsx(CardContent, { className: "p-1.5", children: _jsx(EvalGraph, { chart: chart, shownPly: ply, onSelect: (target) => select(target) }) }) })] })) : (_jsxs(_Fragment, { children: [_jsx(Card, { className: "min-h-16 flex-1 basis-0 overflow-y-auto", children: _jsx(CardContent, { className: "px-2", children: moveList }) }), navigation, _jsx(Card, { className: "min-h-24 flex-1 basis-0", children: _jsx(CardContent, { className: "h-full p-1.5", children: _jsx(EvalGraph, { chart: chart, shownPly: ply, onSelect: (target) => select(target), vertical: true }) }) })] }))] }), tournamentId && (_jsxs(_Fragment, { children: [_jsx("div", { className: "game-switch hidden lg:flex", children: foldedHere ? (_jsx(FoldSwitch, { fold: fold, onFold: setFold })) : (_jsx(PanelSwitch, { wide: shownWide, onSwap: () => setWide(shownWide === 'moves' ? 'tournament' : 'moves') })) }), _jsx("div", { ref: tournamentColumn, className: "game-tournament flex min-w-0 flex-col gap-3", children: _jsx(LiveTournament, { id: tournamentId, current: id, wide: tournamentWide, onDetails: () => (foldedHere ? setFold('left') : setWide('tournament')) }) })] }))] }));
}
