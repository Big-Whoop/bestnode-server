import { useEffect, useState } from 'react';
import { ARROW_COLORS, kinds } from '@/lib/arrows';
import { formatClock, remaining } from '@/lib/clock';
import { entrantOf } from '@/lib/names';
import { numberedLine } from '@/lib/positions';
import { count, formatCp, formatScore, formatWdl } from '@/lib/score';
import type { Analysis, Clocks, Color, Competitor, PonderView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The most lines a bar shows: the main line across the top row, then three rows of two. */
const MAX_LINES = 7;

/**
 * A side's bar in the colour of its pieces, as high as four rows of text. Sizes follow importance: the player
 * large, the clock larger still, the engine's numbers medium to small, the main line small, the others tiny. From the left: its clock (the running
 * one ticks every 100 ms and its bar pulses gently; below it, while the game runs, the side's tolerance budget,
 * F12), its engine in three rows (short name, the engine's own name, the client), a small box with the best
 * line's score, win/draw/loss chances, speed and depth, and in the rest the lines the engine found in up to four
 * rows, each cut where it overflows: the main line across the top, more than three others in two columns. While the engine ponders, its ponder analysis, marked
 * under the clock.
 * Where the bar is narrow (under 30rem, a phone) the lines go to rows of their own below, at most four.
 */
export function PlayerBar({
  color,
  competitor,
  name,
  clocks,
  clocksAt,
  analysis,
  ponder,
  startFen,
}: {
  color: Color;
  competitor: Competitor;
  /** The side's short name; the whole entrant is in the tooltip. */
  name: string;
  clocks: Clocks;
  clocksAt: number;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  startFen: string;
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

  const shown = ponder ? ponder.analysis : analysis;
  const lines = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank).slice(0, MAX_LINES) : [];
  const best = lines[0];
  const marks = kinds(shown);

  return (
    <div
      className={cn(
        'player-bar flex flex-wrap items-stretch gap-x-2 gap-y-1.5 rounded-lg px-2 py-1.5 text-xs leading-5 @[30rem]:h-[6.25rem] @[30rem]:flex-nowrap',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <div className="flex min-w-[9rem] shrink-0 flex-col items-center justify-center gap-0.5">
        <div
          className={cn(
            'rounded-md px-2 py-0.5 font-mono text-3xl leading-9 font-medium tabular-nums',
            running ? 'bg-info-strong text-info-foreground' : 'bg-muted',
          )}
          aria-label={`${color} clock`}
        >
          {formatClock(ms)}
        </div>
        {budget != null && (
          <span
            className="text-muted-foreground font-mono tabular-nums"
            title="Tolerance budget left: how much later than its engine's own time this side may report a move"
            aria-label={`${color} tolerance budget`}
          >
            ±{(budget / 1000).toFixed(2)} s
          </span>
        )}
        {ponder && (
          <span className="bg-warning/15 text-warning max-w-full truncate rounded px-1.5 font-medium" title={`pondering on ${ponder.san}`}>
            ponder {ponder.san}
          </span>
        )}
      </div>
      <div className="flex min-w-0 flex-1 flex-col justify-center @[30rem]:max-w-44">
        <div className="flex items-center gap-1.5 text-lg leading-6 font-semibold">
          <span
            className={cn(
              'inline-block h-3.5 w-3.5 shrink-0 rounded-full border border-border',
              color === 'white' ? 'bg-[var(--bar-white-background)]' : 'bg-[var(--bar-black-background)]',
            )}
          />
          <span className="truncate" title={entrantOf(competitor)}>
            {name}
          </span>
        </div>
        <div className="text-muted-foreground truncate" title={competitor.idName ?? undefined}>
          {competitor.idName || competitor.engine}
        </div>
        <div className="text-muted-foreground truncate" title={competitor.client}>
          {competitor.client}
        </div>
      </div>
      <div
        className="bg-muted flex w-24 shrink-0 flex-col justify-center overflow-hidden rounded-md px-1.5 tabular-nums whitespace-nowrap"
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
      <div className="min-w-0 basis-full @[30rem]:basis-0 @[30rem]:flex-[2_1_0%]" aria-label={`${color} lines`}>
        {lines.length === 0 ? (
          <p className="text-muted-foreground flex h-full items-center">No analysis.</p>
        ) : (
          <div className={cn('grid grid-cols-1 gap-x-3', lines.length > 4 && '@[30rem]:grid-cols-2')}>
            {lines.map((line, index) => {
              const text = numberedLine(line.san, startFen, shown!.ply);
              return (
                <div
                  key={line.rank}
                  className={cn(
                    'flex min-w-0 items-center gap-1.5 whitespace-nowrap',
                    index === 0 ? 'col-span-full text-xs' : 'text-[10px]',
                    index >= 4 && '@max-[30rem]:hidden',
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
