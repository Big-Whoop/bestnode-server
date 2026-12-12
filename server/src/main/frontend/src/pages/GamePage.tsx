import { useEffect, useMemo, useState } from 'react';
import { AnalysisPanel } from '@/components/AnalysisPanel';
import { Board } from '@/components/Board';
import { ClockView } from '@/components/ClockView';
import { EvalGraph } from '@/components/EvalGraph';
import { MoveList } from '@/components/MoveList';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { Switch } from '@/components/ui/switch';
import { useGameStream } from '@/lib/api';
import { arrows } from '@/lib/arrows';
import { formatTimeControl } from '@/lib/clock';
import { following, lineSlots, panelAnalysis, scoreChart, shownAnalysis, shownPly, shownPonder } from '@/lib/gameState';
import { positions } from '@/lib/positions';
import { Link } from '@/components/Link';
import { navigate } from '@/lib/router';
import type { Color } from '@/lib/types';
import { useStoredToggle } from '@/lib/useToggle';

/**
 * One game: board with arrows as large as the window allows, clocks, the evaluation graph, moves and, at the
 * bottom, each engine's analysis.
 */
export function GamePage({ id }: { id: string }) {
  const [state, select] = useGameStream(id);
  const [orientation, setOrientation] = useState<Color>('white');
  const [showArrows, setShowArrows] = useStoredToggle('bestnode.arrows', true);
  const [showReply, setShowReply] = useStoredToggle('bestnode.reply', true);
  const view = state.view;

  const all = useMemo(
    () => (view ? positions(view.header.startFen, view.moves.map((move) => move.uci)) : []),
    [view?.header.startFen, view?.moves],
  );
  const chart = useMemo(() => (view ? scoreChart(view) : null), [view?.moves]);
  const ply = shownPly(state);
  const follows = following(state);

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
  const status =
    view.status === 'running'
      ? 'Live'
      : view.end?.result
        ? `${view.end.result} · ${view.end.termination}${view.end.reason ? ` (${view.end.reason})` : ''}`
        : `Not counted · ${view.end?.termination ?? ''}`;

  return (
    <div className="game-layout grid gap-4">
      <div className="board-column mx-auto flex w-full flex-col gap-2">
        <ClockView color={top} competitor={header[top]} clocks={view.clocks} clocksAt={state.clocksAt} />
        <Board
          fen={position.fen}
          orientation={orientation}
          turn={position.turn}
          check={position.check}
          lastMove={position.lastMove}
          arrows={shown}
        />
        <ClockView color={bottom} competitor={header[bottom]} clocks={view.clocks} clocksAt={state.clocksAt} />
        <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
          <Button variant="outline" onClick={() => select(ply - 1)} aria-label="previous move">
            ‹
          </Button>
          <Button variant="outline" onClick={() => select(ply + 1)} aria-label="next move">
            ›
          </Button>
          <Button variant="outline" onClick={() => setOrientation(orientation === 'white' ? 'black' : 'white')}>
            Flip
          </Button>
          {!follows && (
            <Button onClick={() => select(null)}>{view.status === 'running' ? 'Live' : 'Last move'}</Button>
          )}
          <Switch checked={showArrows} onCheckedChange={setShowArrows} label="Arrows" />
          <Switch checked={showReply} onCheckedChange={setShowReply} label="Expected reply" />
        </div>
      </div>
      <div className="flex min-w-0 flex-col gap-4">
        <Card>
          <CardHeader>
            <div className="min-w-0">
              {header.tournamentId ? (
                <Link href={`/tournaments/${encodeURIComponent(header.tournamentId)}`} className="text-muted-foreground text-xs hover:underline">
                  ← {header.event ?? 'Tournament'}
                </Link>
              ) : (
                <button type="button" className="text-muted-foreground text-xs hover:underline" onClick={() => navigate('/')}>
                  ← All games
                </button>
              )}
              <h1 className="truncate font-semibold">
                {header.white.client} – {header.black.client}
              </h1>
              <p className="text-muted-foreground text-xs">
                Round {header.round} · {formatTimeControl(header.timeControl.initialMs, header.timeControl.incrementMs)}
              </p>
            </div>
            <div className="flex flex-col items-end gap-1 text-sm">
              <span
                className={view.status === 'running' ? 'rounded bg-red-600 px-2 font-semibold text-white' : 'font-semibold'}
              >
                {status}
              </span>
              {view.status === 'finished' && view.end?.result && (
                <a className="text-xs underline" href={`/api/games/${encodeURIComponent(id)}/pgn`}>
                  PGN
                </a>
              )}
            </div>
          </CardHeader>
          {state.error && (
            <CardContent className="text-sm text-red-700 dark:text-red-400">{state.error}</CardContent>
          )}
        </Card>
        <Card>
          <CardContent>
            <EvalGraph chart={chart!} shownPly={ply} onSelect={(target) => select(target)} />
          </CardContent>
        </Card>
        <Card>
          <CardContent className="max-h-80 overflow-y-auto">
            <MoveList moves={view.moves} startFen={header.startFen} shownPly={ply} onSelect={(target) => select(target)} />
          </CardContent>
        </Card>
        <Card>
          <CardContent className="grid gap-3 sm:grid-cols-2">
            {(['white', 'black'] as const).map((color) => (
              <AnalysisPanel
                key={color}
                competitor={header[color]}
                analysis={panelAnalysis(state, color)}
                ponder={shownPonder(state, color)}
                live={follows && view.status === 'running' && view.clocks.running === color}
                startFen={header.startFen}
                slots={slots}
              />
            ))}
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
