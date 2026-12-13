import { type CSSProperties, useEffect, useMemo, useRef, useState } from 'react';
import { AnalysisPanel } from '@/components/AnalysisPanel';
import { Board } from '@/components/Board';
import { ClockView } from '@/components/ClockView';
import { EngineInfo } from '@/components/EngineInfo';
import { EvalGraph } from '@/components/EvalGraph';
import { GameInterruption } from '@/components/Interruption';
import { LiveTournament } from '@/components/LiveTournament';
import { MoveList } from '@/components/MoveList';
import { PanelSwitch } from '@/components/PanelSwitch';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { useGameStream } from '@/lib/api';
import { arrows } from '@/lib/arrows';
import { formatTimeControl } from '@/lib/clock';
import { endText, following, lineSlots, panelAnalysis, scoreChart, shownAnalysis, shownPly, shownPonder } from '@/lib/gameState';
import { positions } from '@/lib/positions';
import { entrantOf, shortNames } from '@/lib/names';
import { navigate } from '@/lib/router';
import type { Color } from '@/lib/types';
import { useKeptScroll } from '@/lib/useKeptScroll';
import { useMediaQuery, useStoredToggle } from '@/lib/useToggle';

/**
 * One game. The board as large as the window allows between the players' bars (controls and toggles between
 * name and clock). Beside it, as high as board and bars, the middle column and the live tournament, one compact
 * and one wide, swapped by a bar between them and by stepping back. The middle column has each engine's info
 * level with its clock, between them the moves and the evaluation graph: compact a short move list and the
 * graph turned upright, wide every line of each engine, the full move list and the graph lying.
 */
export function GamePage({ id }: { id: string }) {
  const [state, select] = useGameStream(id);
  const [orientation, setOrientation] = useState<Color>('white');
  const [showArrows, setShowArrows] = useStoredToggle('bestnode.arrows', true);
  const [showReply, setShowReply] = useStoredToggle('bestnode.reply', true);
  const [wide, setWide] = useState<'moves' | 'tournament'>('tournament');
  const view = state.view;
  const large = useMediaQuery('(min-width: 1024px)');
  const boardColumn = useRef<HTMLDivElement>(null);
  const [stackHeight, setStackHeight] = useState<number | null>(null);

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
  const slots = lineSlots(view);
  const shown = arrows(shownAnalysis(state), { arrows: showArrows, reply: showReply });
  const top: Color = orientation === 'white' ? 'black' : 'white';
  const bottom: Color = orientation;
  const { header } = view;
  const shortName = shortNames([entrantOf(header.white), entrantOf(header.black)]);
  const nameOf = (color: Color) => shortName(entrantOf(header[color]));
  const status = view.status === 'running' ? 'Live' : endText(view.end);

  const controls = (
    <>
      <Button variant="outline" className="h-8 px-2.5" onClick={() => select(ply - 1)} aria-label="previous move">
        ‹
      </Button>
      <Button variant="outline" className="h-8 px-2.5" onClick={() => select(ply + 1)} aria-label="next move">
        ›
      </Button>
      {!follows && (
        <Button className="h-8 px-2.5" onClick={() => select(null)}>
          {view.status === 'running' ? 'Live' : 'Last move'}
        </Button>
      )}
      <Button variant="outline" className="h-8 px-2.5" onClick={() => setOrientation(orientation === 'white' ? 'black' : 'white')}>
        Flip
      </Button>
    </>
  );
  const toggles = (
    <>
      <Switch checked={showArrows} onCheckedChange={setShowArrows} label="Arrows" />
      <Switch checked={showReply} onCheckedChange={setShowReply} label="Expected reply" />
    </>
  );
  const tournamentId = header.tournamentId;
  const shownWide = tournamentId ? wide : 'moves';

  const gameCard = (
    <Card>
      <CardHeader className="border-b-0">
        <div className="min-w-0">
          {!tournamentId && (
            <button type="button" className="text-muted-foreground text-xs hover:underline" onClick={() => navigate('/')}>
              ← All games
            </button>
          )}
          <h1 className="truncate font-semibold">
            {nameOf('white')} – {nameOf('black')}
          </h1>
          <p className="text-muted-foreground text-xs">
            Round {header.round} · {formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs)}
          </p>
        </div>
        <div className="flex flex-col items-end gap-1 text-sm">
          <span className={view.status === 'running' ? 'rounded bg-info-strong px-2 font-semibold text-info-foreground' : 'font-semibold'}>
            {status}
          </span>
          {view.status === 'finished' && (view.end?.result || view.end?.interrupted) && (
            <a className="text-xs underline" href={`/api/games/${encodeURIComponent(id)}/pgn`}>
              PGN
            </a>
          )}
        </div>
      </CardHeader>
      {state.error && <CardContent className="text-sm text-danger">{state.error}</CardContent>}
    </Card>
  );

  const middleWide = shownWide === 'moves' || !large;
  const info = (color: Color) =>
    middleWide ? (
      <Card>
        <CardContent>
          <AnalysisPanel
            competitor={header[color]}
            name={nameOf(color)}
            analysis={panelAnalysis(state, color)}
            ponder={shownPonder(state, color)}
            live={follows && view.status === 'running' && view.clocks.running === color}
            startFen={header.startFen}
            slots={slots}
            scroll={!follows}
          />
        </CardContent>
      </Card>
    ) : (
      <Card className="shrink-0">
        <CardContent className="px-2 py-1.5">
          <EngineInfo analysis={panelAnalysis(state, color)} ponder={shownPonder(state, color)} startFen={header.startFen} />
        </CardContent>
      </Card>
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

  return (
    <div
      className="game-layout grid gap-3"
      data-wide={shownWide}
      data-tournament={tournamentId ? 'yes' : 'no'}
      style={stackHeight ? ({ '--stack-h': `${stackHeight}px` } as CSSProperties) : undefined}
    >
      <div ref={boardColumn} className="board-column mx-auto flex w-full min-w-0 flex-col gap-2">
        <ClockView color={top} competitor={header[top]} name={nameOf(top)} clocks={view.clocks} clocksAt={state.clocksAt}>
          {controls}
        </ClockView>
        <Board
          fen={position.fen}
          orientation={orientation}
          turn={position.turn}
          check={position.check}
          lastMove={position.lastMove}
          arrows={shown}
        />
        <ClockView color={bottom} competitor={header[bottom]} name={nameOf(bottom)} clocks={view.clocks} clocksAt={state.clocksAt}>
          {toggles}
        </ClockView>
      </div>
      <div className="game-middle flex min-w-0 flex-col gap-2">
        {!tournamentId && gameCard}
        <GameInterruption id={id} view={view} />
        {info(top)}
        {middleWide ? (
          <>
            <Card className="game-moves-list min-h-24 flex-1 overflow-y-auto">
              <CardContent>{moveList}</CardContent>
            </Card>
            <Card className="shrink-0">
              <CardContent className="p-1.5">
                <EvalGraph chart={chart!} shownPly={ply} onSelect={(target) => select(target)} />
              </CardContent>
            </Card>
          </>
        ) : (
          <div className="flex min-h-0 flex-1 flex-col gap-2">
            <Card className="max-h-[50%] shrink-0 overflow-y-auto">
              <CardContent className="px-2">{moveList}</CardContent>
            </Card>
            <Card className="min-h-0 flex-1">
              <CardContent className="h-full p-1.5">
                <EvalGraph chart={chart!} shownPly={ply} onSelect={(target) => select(target)} vertical />
              </CardContent>
            </Card>
          </div>
        )}
        {info(bottom)}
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
