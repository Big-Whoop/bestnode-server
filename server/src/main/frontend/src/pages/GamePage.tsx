import { t } from '@/lib/i18n';
import { type CSSProperties, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Board } from '@/components/Board';
import { EvalGraph } from '@/components/EvalGraph';
import { GameInfo } from '@/components/GameInfo';
import { GameInterruption } from '@/components/Interruption';
import { LiveTournament } from '@/components/LiveTournament';
import { MoveList } from '@/components/MoveList';
import { MoveNavigation } from '@/components/MoveNavigation';
import { type Fold, FoldSwitch, PanelSwitch } from '@/components/PanelSwitch';
import { EvalBar } from '@/components/EvalBar';
import { EngineLines, linesHeight, PlayerBar } from '@/components/PlayerBar';
import { controlOf, oddsBadge, toControlText } from '@/lib/clock';
import { Card, CardContent } from '@/components/ui/card';
import { useGameStream } from '@/lib/api';
import { type ArrowMode, arrowOptions, arrows, storedArrowMode } from '@/lib/arrows';
import { following, lineRows, lineSlots, panelAnalysis, scoreChart, shownAnalysis, shownEval, shownPly, shownPonder, terminationText } from '@/lib/gameState';
import { positions } from '@/lib/positions';
import { reasonText } from '@/lib/reason';
import { displayNames, entrantOf, namedOf } from '@/lib/names';
import { loadBadge } from '@/lib/parallel';
import { navigate } from '@/lib/router';
import type { Color, TournamentView } from '@/lib/types';
import { useKeptScroll } from '@/lib/useKeptScroll';
import { useMediaQuery } from '@/lib/useToggle';

/** The board column's least width, in rem, for the players' bars beside each other: any less and the names are cut to a few letters. */
const BESIDE_REM = 40;
/** Desktop windows too narrow for a wide middle or tournament column beside the bars (index.css). */
const FOLDED = '(min-width: 1024px) and (max-width: 1439.98px)';
/** Pixels the board column may end above the window's room and still set the columns' height. */
const ROOM_SLACK = 8;

/**
 * One game. The board as large as the window allows, with the players' bars side by side above it (White left,
 * Black right, the clocks in the middle, the engines' numbers between) and each engine's lines side by side
 * below it; where that has no room (a phone, a tablet), White's bar and lines above it and Black's below it. Beside it, as high as board and bars or down to the window's bottom edge, the middle column and the live tournament, one compact and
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
  const folded = useMediaQuery(FOLDED);
  const [fold, setFold] = useState<Fold>('middle');
  const [tournament, setTournament] = useState<TournamentView | null>(null);
  const boardColumn = useRef<HTMLDivElement>(null);
  // the result card over the final position, until it is clicked away; it comes back after stepping back
  const [endHidden, setEndHidden] = useState(false);
  const besideProbe = useRef<HTMLDivElement>(null);
  const [beside, setBeside] = useState(true);
  const [stackHeight, setStackHeight] = useState<number | null>(null);

  // Where the players' bars have no room beside each other, White's bar and lines go above the board and Black's
  // below it (Peter, 2026-12-26). The probe is as wide as the board column is with the bars beside each other
  // (index.css), whichever way they are now, so the answer does not change what it is measured on.
  useLayoutEffect(() => {
    const probe = besideProbe.current;
    if (!probe) {
      return undefined;
    }
    const measure = () => {
      const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16;
      setBeside(probe.getBoundingClientRect().width >= BESIDE_REM * rem);
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(probe);
    return () => observer.disconnect();
  }, [view != null]);

  // The middle and the tournament column are as high as the players' bars and the board between them, and reach
  // down to the window's bottom edge where the window's width keeps the board smaller (Peter, 2026-12-14).
  useEffect(() => {
    const element = boardColumn.current;
    // below 1024px the columns stand under the board and take no height from it (index.css)
    if (!element || !large) {
      return undefined;
    }
    const measure = () => {
      const column = element.getBoundingClientRect();
      // the page's frame around the header and the main part (App.tsx)
      const page = element.closest('main')?.parentElement;
      const padding = page ? parseFloat(getComputedStyle(page).paddingBottom) || 0 : 0;
      const room = document.documentElement.clientHeight - (column.top + window.scrollY) - padding;
      // a board as high as the window allows leaves a few pixels: then the columns end with the board column
      setStackHeight(room - column.height > ROOM_SLACK ? room : column.height);
    };
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    window.addEventListener('resize', measure);
    return () => {
      observer.disconnect();
      window.removeEventListener('resize', measure);
    };
  }, [view != null, large]);

  const all = useMemo(
    () => (view ? positions(view.header.startFen, view.moves.map((move) => move.uci)) : []),
    [view?.header.startFen, view?.moves],
  );
  const fens = useMemo(() => all.map((position) => position.fen), [all]);
  const chart = useMemo(() => (view ? scoreChart(view) : null), [view?.moves]);
  const ply = shownPly(state);
  const follows = following(state);
  const atEnd = view != null && ply >= view.moves.length;
  useEffect(() => {
    if (!atEnd) {
      setEndHidden(false);
    }
  }, [atEnd]);

  // Stepping back shows the moves wide, back to live the tournament; the switch bar swaps them by hand.
  useEffect(() => {
    setWide(follows ? 'tournament' : 'moves');
  }, [follows]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      // Not while typing, nor behind the start position's dialog.
      if (event.target instanceof HTMLInputElement || document.querySelector('dialog[open]') || !view) {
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
      <p className="text-muted-foreground p-4 text-sm">{state.error ?? t('gamePage.loading')}</p>
    );
  }

  const position = all[Math.min(ply, all.length - 1)];
  const shown = arrows(shownAnalysis(state), arrowOptions(arrowMode));
  const { header } = view;
  // over the final position of an ended game, as on the live boards: the result and why the game ended
  const end =
    view.status !== 'running' && view.end && atEnd && !endHidden
      ? {
          result: view.end.result ?? (view.end.interrupted ? t('gamePage.interrupted') : t('gamePage.notCounted')),
          reason: reasonText(view.end.reason) || (view.end.termination && terminationText(view.end.termination)),
          onHide: () => setEndHidden(true),
        }
      : null;
  const shortName = displayNames([namedOf(header.white), namedOf(header.black)]);
  const nameOf = (color: Color) => shortName(entrantOf(header[color]));
  // the side's line in its tournament's standings now, while the tournament column shows that tournament (F23)
  const standingOf = (color: Color) =>
    tournament && tournament.id === header.tournamentId
      ? tournament.standings.standings.find((standing) => standing.entrant === entrantOf(header[color])) ?? null
      : null;
  // the side's time odds (F35): "×2: 120+2" from its tournament's settings; the game info shows both clocks
  const oddsOf = (color: Color) => {
    const percent = tournament && tournament.id === header.tournamentId
      ? tournament.settings.timeOdds?.[entrantOf(header[color])]
      : undefined;
    return percent != null && tournament ? oddsBadge(controlOf(tournament.settings), percent) : null;
  };
  const tournamentId = header.tournamentId;
  const shownWide = tournamentId ? wide : 'moves';
  const foldedHere = folded && tournamentId != null;
  const middleWide = !large || (foldedHere ? fold === 'right' : shownWide === 'moves');
  const tournamentWide = foldedHere ? fold === 'left' : shownWide === 'tournament';

  const title = !tournamentId && (
    <div className="min-w-0">
      <button type="button" className="text-muted-foreground hover:underline" onClick={() => navigate('/games')}>
        {t('gamePage.allGames')}
      </button>
      <h1 className="truncate text-sm font-semibold">
        {nameOf('white')} – {nameOf('black')}
      </h1>
    </div>
  );
  const evaluation = shownEval(state);
  const slots = lineSlots(view);
  const bar = (color: Color) => (
    <PlayerBar
      color={color}
      beside={beside}
      competitor={header[color]}
      name={nameOf(color)}
      clocks={view.clocks}
      clocksAt={state.clocksAt}
      analysis={panelAnalysis(state, color)}
      ponder={shownPonder(state, color)}
      load={loadBadge(view, color)}
      loadRunning={view.status === 'running'}
      standing={standingOf(color)}
      odds={oddsOf(color)}
      toControl={toControlText(header, view.moves, color)}
    />
  );
  const engine = (color: Color) => (
    <EngineLines
      color={color}
      beside={beside}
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
      data-bars={beside ? 'beside' : 'around'}
      data-fold={foldedHere ? fold : undefined}
      data-tournament={tournamentId ? 'yes' : 'no'}
      style={
        {
          '--lines-h': linesHeight(lineRows(slots)),
          ...(stackHeight ? { '--stack-h': `${stackHeight}px` } : {}),
        } as CSSProperties
      }
    >
      <div ref={besideProbe} className="beside-probe" aria-hidden />
      <div ref={boardColumn} className="board-column mx-auto flex w-full min-w-0 flex-col gap-2">
        {beside ? (
          <div className="flex gap-2">
            {bar('white')}
            {bar('black')}
          </div>
        ) : (
          <>
            {bar('white')}
            {engine('white')}
          </>
        )}
        <EvalBar share={evaluation?.share ?? 0.5} text={evaluation?.text ?? null} className="h-2" />
        <Board
          fen={position.fen}
          orientation={orientation}
          turn={position.turn}
          check={position.check}
          lastMove={position.lastMove}
          arrows={shown}
          end={end}
        />
        {beside ? (
          <div className="flex gap-2">
            {engine('white')}
            {engine('black')}
          </div>
        ) : (
          <>
            {bar('black')}
            {engine('black')}
          </>
        )}
      </div>
      <div className="game-middle flex min-w-0 flex-col gap-2">
        <GameInfo
          id={id}
          view={view}
          title={title}
          orientation={orientation}
          fens={fens}
          ply={ply}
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
            {foldedHere ? (
              <FoldSwitch fold={fold} onFold={setFold} />
            ) : (
              <PanelSwitch wide={shownWide} onSwap={() => setWide(shownWide === 'moves' ? 'tournament' : 'moves')} />
            )}
          </div>
          <div ref={tournamentColumn} className="game-tournament flex min-w-0 flex-col gap-3">
            <LiveTournament
              id={tournamentId}
              current={id}
              wide={tournamentWide}
              onDetails={() => (foldedHere ? setFold('left') : setWide('tournament'))}
              onView={setTournament}
            />
          </div>
        </>
      )}
    </div>
  );
}
