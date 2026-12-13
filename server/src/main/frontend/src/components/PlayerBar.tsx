import { useEffect, useState } from 'react';
import { ARROW_COLORS, kinds } from '@/lib/arrows';
import { formatClock, remaining } from '@/lib/clock';
import { detailOf, entrantOf } from '@/lib/names';
import { numberedLine } from '@/lib/positions';
import { count, formatCp, formatScore, formatWdl } from '@/lib/score';
import type { Analysis, Clocks, Color, Competitor, PonderView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The most lines a bar shows: the main line across the top row, then three rows of two. */
const MAX_LINES = 7;

/**
 * A side's bar in the colour of its pieces, half the board's width, above the board beside the other side's:
 * White's name on the left and clock on the right, Black's mirrored, so the clocks meet in the middle. The
 * running clock ticks every 100 ms and its bar pulses gently; beside the clock, while the game runs, the side's
 * tolerance budget for moves its client reports late (F12).
 */
export function PlayerBar({
  color,
  competitor,
  name,
  clocks,
  clocksAt,
}: {
  color: Color;
  competitor: Competitor;
  /** The side's short name; the whole entrant is in the tooltip. */
  name: string;
  clocks: Clocks;
  clocksAt: number;
}) {
  const running = clocks.running === color;
  const [now, setNow] = useState(() => performance.now());
  useEffect(() => {
    if (!running) {
      return undefined;
    }
    const timer = window.setInterval(() => setNow(performance.now()), 100);
    return () => window.clearInterval(timer);
  }, [running]);
  const ms = remaining(clocks, color, clocksAt, running ? now : clocksAt);
  const budget = color === 'white' ? clocks.whiteBudgetMs : clocks.blackBudgetMs;
  const mirrored = color === 'black';
  return (
    <div
      className={cn(
        'player-bar flex min-w-0 flex-1 items-center justify-between gap-x-2 rounded-lg px-2 py-1',
        mirrored && 'flex-row-reverse',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <div className={cn('min-w-0', mirrored && 'text-right')}>
        <div className={cn('flex items-center gap-2 font-medium', mirrored && 'flex-row-reverse')}>
          <span
            className={cn(
              'inline-block h-3 w-3 shrink-0 rounded-full border border-border',
              color === 'white' ? 'bg-[var(--bar-white-background)]' : 'bg-[var(--bar-black-background)]',
            )}
          />
          <span className="truncate" title={entrantOf(competitor)}>
            {name}
          </span>
        </div>
        <div className="text-muted-foreground truncate text-xs">{detailOf(competitor.idName, competitor.client)}</div>
      </div>
      <div className={cn('flex shrink-0 items-center gap-2', mirrored && 'flex-row-reverse')}>
        {budget != null && (
          <span
            className="text-muted-foreground hidden font-mono text-xs tabular-nums @[30rem]:inline"
            title="Tolerance budget left: how much later than its engine's own time this side may report a move"
            aria-label={`${color} tolerance budget`}
          >
            ±{(budget / 1000).toFixed(2)} s
          </span>
        )}
        <div
          className={cn(
            'rounded-md px-2 py-1 font-mono text-xl tabular-nums',
            running ? 'bg-info-strong text-info-foreground' : 'bg-muted',
          )}
          aria-label={`${color} clock`}
        >
          {formatClock(ms)}
        </div>
      </div>
    </div>
  );
}

/**
 * A side's engine below the board, in the colour of its pieces and half the board's width: a small box with the
 * best line's score, win/draw/loss chances, speed and depth, and beside it the lines the engine found in up to
 * four rows, each cut where it overflows: the main line across the top, more than three others in two columns.
 * Sizes follow importance: the numbers medium to small, the main line small, the others tiny. While the engine
 * ponders, its ponder analysis, marked on the main line. Where the board is narrow (under 30rem, a phone) the
 * two go below each other.
 */
export function EngineAnalysis({
  color,
  analysis,
  ponder,
  startFen,
}: {
  color: Color;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  startFen: string;
}) {
  const shown = ponder ? ponder.analysis : analysis;
  const lines = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank).slice(0, MAX_LINES) : [];
  const best = lines[0];
  const marks = kinds(shown);
  return (
    <div
      className={cn(
        'player-bar flex min-w-0 flex-1 items-stretch gap-2 rounded-lg px-2 py-1.5 text-xs leading-5 @[30rem]:h-[6.25rem]',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      aria-label={`${color} engine`}
    >
      <div
        className="bg-muted flex w-[5.5rem] shrink-0 flex-col justify-center overflow-hidden rounded-md px-1.5 tabular-nums whitespace-nowrap"
        aria-label={`${color} engine stats`}
      >
        <div className="text-sm font-semibold">{(best && formatCp(best.score, shown!.color)) || 'cp –'}</div>
        <div className="text-muted-foreground">{(best && formatWdl(best.score, shown!.color)) || 'wdl –'}</div>
        <div className="text-muted-foreground" title={`nodes ${count(best?.nodes)}`}>
          nps {count(best?.nps)}
        </div>
        <div className="text-muted-foreground">
          depth {best?.depth ?? '–'}/{best?.selDepth ?? '–'}
        </div>
      </div>
      <div className="min-w-0 flex-1" aria-label={`${color} lines`}>
        {lines.length === 0 ? (
          <p className="text-muted-foreground flex h-full items-center">No analysis.</p>
        ) : (
          <div className={cn('grid grid-cols-1 gap-x-2', lines.length > 4 && 'grid-cols-2')}>
            {lines.map((line, index) => {
              const text = numberedLine(line.san, startFen, shown!.ply);
              return (
                <div
                  key={line.rank}
                  className={cn(
                    'flex min-w-0 items-center gap-1 whitespace-nowrap',
                    index === 0 ? 'col-span-full text-xs' : 'text-[10px]',
                  )}
                  title={text}
                >
                  <span
                    className="h-2 w-2 shrink-0 rounded-full"
                    style={{ background: ARROW_COLORS[marks.get(line.rank) ?? 'bad'] }}
                  />
                  <span className={cn('shrink-0 tabular-nums', index === 0 ? 'w-11 font-semibold' : 'w-9 font-medium')}>
                    {formatScore(line.score, shown!.color) || '–'}
                  </span>
                  {index === 0 && ponder && (
                    <span className="bg-warning/15 text-warning shrink-0 rounded px-1 font-medium" title={`pondering on ${ponder.san}`}>
                      ponder {ponder.san}
                    </span>
                  )}
                  <span className={cn('truncate', index === 0 ? 'font-medium' : 'text-muted-foreground')}>{text}</span>
                </div>
              );
            })}
          </div>
        )}
      </div>
    </div>
  );
}
