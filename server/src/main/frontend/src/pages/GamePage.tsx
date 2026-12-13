import { type CSSProperties, useEffect, useMemo, useRef, useState } from 'react';
import { Board } from '@/components/Board';
import { EvalGraph } from '@/components/EvalGraph';
import { GameInfo } from '@/components/GameInfo';
import { GameInterruption } from '@/components/Interruption';
import { LiveTournament } from '@/components/LiveTournament';
import { MoveList } from '@/components/MoveList';
import { MoveNavigation } from '@/components/MoveNavigation';
import { PanelSwitch } from '@/components/PanelSwitch';
import { EngineLines, linesHeight, PlayerBar } from '@/components/PlayerBar';
import { Card, CardContent } from '@/components/ui/card';
import { useGameStream } from '@/lib/api';
import { type ArrowMode, arrowOptions, arrows, storedArrowMode } from '@/lib/arrows';
import { following, lineRows, lineSlots, panelAnalysis, scoreChart, shownAnalysis, shownPly, shownPonder } from '@/lib/gameState';
import { positions } from '@/lib/positions';
import { entrantOf, shortNames } from '@/lib/names';
import { navigate } from '@/lib/router';
import type { Color } from '@/lib/types';
import { useKeptScroll } from '@/lib/useKeptScroll';
import { useMediaQuery } from '@/lib/useToggle';

/**
 * The narrowest board column that holds both players' bars side by side: per bar a 10rem name column (longer
 * names are cut), the engine figures, the clock, the gaps and padding (about 14.75rem), and the gap between the
 * bars. Below it the bars stack, so the names are never cut shorter. Matches the @[50rem] classes.
 */
const SIDE_BY_SIDE_REM = 50;

/**
 * One game. The board as large as the window allows, with the players' bars side by side above it (White left,
 * Black right, the clocks in the middle, the engines' numbers between) and each engine's lines side by side
 * below it. Beside it, as high as board and bars, the middle column and the live tournament, one compact and
 * one wide, swapped by a bar between them and by stepping back. The middle column has the game's info box with
 * the board's options on top, then the moves with the buttons to step through them and the evaluation graph:
 * compact a short move list and the graph turned upright, wide the full move list and the graph lying.
 */
export function GamePage({ id }: { id: string }) {
  const [state, select] = useGameStream(id);
  const [orientation, setOrientation] = useState<Color>('white');
  const [arrowMode, setArrowMode] = useState<ArrowMode>(() =>
    storedArrowMode(
      window.localStorage.getItem('bestnode.arrowMode'),
      window.localStorage.getItem('bestnode.arrows'),
      window.localStorage.getItem('bestnode.reply'),
    ),
  );
  const chooseArrows = (mode: ArrowMode) => {
    window.localStorage.setItem('bestnode.arrowMode', mode);
    setArrowMode(mode);
  };
  const [wide, setWide] = useState<'moves' | 'tournament'>('tournament');
  const view = state.view;
  const large = useMediaQuery('(min-width: 1024px)');
  const boardColumn = useRef<HTMLDivElement>(null);
  const [stackHeight, setStackHeight] = useState<number | null>(null);
  const [barsStacked, setBarsStacked] = useState(false);

  // The middle and the tournament column are as high as the players' bars and the board between them. Below
  // SIDE_BY_SIDE_REM the bars and the lines stack (the @[50rem] classes), and the board leaves room for both.
  useEffect(() => {
    const element = boardColumn.current;
    if (!element) {
      return undefined;
    }
    const observer = new ResizeObserver(() => {
      const box = element.getBoundingClientRect();
      const rem = parseFloat(getComputedStyle(document.documentElement).fontSize);
      setStackHeight(box.height);
      setBarsStacked(box.width < SIDE_BY_SIDE_REM * rem);
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, [view != null]);

  const all = useMemo(
    () => (view ? positions(view.header.startFen, view.moves.map((move) => move.uci)) : []),
    [view?.header.startFen, view?.moves],
  );
  const chart = useMemo(() => (view ? scoreChart(view) : null), [view?.moves]);
  const ply = shownPly(state);
  const follows = following(state);

  // Stepping back shows the moves wide, back to live the tournament; the switch bar swaps them by hand.
  useEffect(() => {
    setWide(follows ? 'tournament' : 'moves');
  }, [follows]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.target instanceof HTMLInputElement || !view) {
        return;
      }
      const keys: Record<string, number | null> = {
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
    return (
      <p className="text-muted-foreground p-4 text-sm">{state.error ?? 'Loading the game…'}</p>
    );
  }

  const position = all[Math.min(ply, all.length - 1)];
  const shown = arrows(shownAnalysis(state), arrowOptions(arrowMode));
  const { header } = view;
  const shortName = shortNames([entrantOf(header.white), entrantOf(header.black)]);
  const nameOf = (color: Color) => shortName(entrantOf(header[color]));
  const tournamentId = header.tournamentId;
  const shownWide = tournamentId ? wide : 'moves';
  const middleWide = shownWide === 'moves' || !large;

  const title = !tournamentId && (
    <div className="min-w-0">
      <button type="button" className="text-muted-foreground hover:underline" onClick={() => navigate('/')}>
        ← All games
      </button>
      <h1 className="truncate text-sm font-semibold">
        {nameOf('white')} – {nameOf('black')}
      </h1>
    </div>
  );
  const slots = lineSlots(view);
  const bar = (color: Color) => (
    <PlayerBar
      color={color}
      competitor={header[color]}
      name={nameOf(color)}
      clocks={view.clocks}
      clocksAt={state.clocksAt}
      analysis={panelAnalysis(state, color)}
      ponder={shownPonder(state, color)}
    />
  );
  const engine = (color: Color) => (
    <EngineLines
      color={color}
      analysis={panelAnalysis(state, color)}
      ponder={shownPonder(state, color)}
      startFen={header.startFen}
      slots={slots}
    />
  );
  const moveList = (
    <MoveList
      moves={view.moves}
      startFen={header.startFen}
      shownPly={ply}
      onSelect={(target) => select(target)}
      compact={!middleWide}
    />
  );
  const navigation = (
    <MoveNavigation ply={ply} last={view.moves.length} follows={follows} running={view.status === 'running'} select={select} />
  );

  return (
    <div
      className="game-layout grid gap-3"
      data-wide={shownWide}
      data-tournament={tournamentId ? 'yes' : 'no'}
      style={
        {
          '--bars-h': barsStacked ? 'calc(2 * 4.125rem + 0.5rem)' : '4.125rem',
          '--lines-h': barsStacked
            ? `calc(2 * ${linesHeight(lineRows(slots))} + 0.5rem)`
            : linesHeight(lineRows(slots)),
          ...(stackHeight ? { '--stack-h': `${stackHeight}px` } : {}),
        } as CSSProperties
      }
    >
      <div ref={boardColumn} className="board-column @container mx-auto flex w-full min-w-0 flex-col gap-2">
        <div className="flex shrink-0 flex-col gap-2 @[50rem]:flex-row">
          {bar('white')}
          {bar('black')}
        </div>
        <Board
          fen={position.fen}
          orientation={orientation}
          turn={position.turn}
          check={position.check}
          lastMove={position.lastMove}
          arrows={shown}
        />
        <div className="flex shrink-0 flex-col gap-2 @[50rem]:flex-row">
          {engine('white')}
          {engine('black')}
        </div>
      </div>
      <div className="game-middle flex min-w-0 flex-col gap-2">
        <GameInfo
          id={id}
          view={view}
          title={title}
          orientation={orientation}
          options={{
            arrows: arrowMode,
            flipped: orientation === 'black',
            setArrows: chooseArrows,
            setFlipped: (on) => setOrientation(on ? 'black' : 'white'),
          }}
        />
        {state.error && <p className="text-danger text-sm">{state.error}</p>}
        <GameInterruption id={id} view={view} />
        {middleWide ? (
          <>
            <Card className="game-moves-list min-h-24 flex-1 overflow-y-auto">
              <CardContent>{moveList}</CardContent>
            </Card>
            {navigation}
            <Card className="shrink-0">
              <CardContent className="p-1.5">
                <EvalGraph chart={chart!} shownPly={ply} onSelect={(target) => select(target)} />
              </CardContent>
            </Card>
          </>
        ) : (
          <>
            <Card className="min-h-16 flex-1 basis-0 overflow-y-auto">
              <CardContent className="px-2">{moveList}</CardContent>
            </Card>
            {navigation}
            <Card className="min-h-24 flex-1 basis-0">
              <CardContent className="h-full p-1.5">
                <EvalGraph chart={chart!} shownPly={ply} onSelect={(target) => select(target)} vertical />
              </CardContent>
            </Card>
          </>
        )}
      </div>
      {tournamentId && (
        <>
          <div className="game-switch hidden lg:flex">
            <PanelSwitch wide={shownWide} onSwap={() => setWide(shownWide === 'moves' ? 'tournament' : 'moves')} />
          </div>
          <div ref={tournamentColumn} className="game-tournament flex min-w-0 flex-col gap-3">
            <LiveTournament id={tournamentId} current={id} wide={shownWide === 'tournament'} onDetails={() => setWide('tournament')} />
          </div>
        </>
      )}
    </div>
  );
}
