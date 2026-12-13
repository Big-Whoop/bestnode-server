import { useEffect, useState } from 'react';
import { kinds } from '@/lib/arrows';
import { formatClock, remaining } from '@/lib/clock';
import { lineRows } from '@/lib/gameState';
import { entrantOf } from '@/lib/names';
import { numberedLine } from '@/lib/positions';
import { count, formatCp, formatScore, formatWdl } from '@/lib/score';
import type { Analysis, Clocks, Color, Competitor, PonderView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** How the engine's numbers sit in the bar: four rows, or two columns of two. */
export type StatsLayout = 'rows' | 'columns';

/** The analysis a side shows: its ponder analysis while it ponders, else its own. */
function shownOf(analysis: Analysis | null, ponder?: PonderView | null): Analysis | null {
  return ponder ? ponder.analysis : analysis;
}

/**
 * A side's bar in the colour of its pieces, half the board's width, above the board beside the other side's:
 * White's player on the left and clock on the right, Black's mirrored, so the clocks meet in the middle; between
 * them the engine's numbers for its best line (cp, wdl, nps, depth). The player in three rows (short name, the
 * engine's own name, the client), the tolerance budget for moves its client reports late (F12) under the clock.
 * The running clock ticks every 100 ms and its bar pulses gently. Where the board is narrow (a phone) the bars
 * go below each other.
 */
export function PlayerBar({
  color,
  competitor,
  name,
  clocks,
  clocksAt,
  analysis,
  ponder,
  statsLayout,
}: {
  color: Color;
  competitor: Competitor;
  /** The side's short name; the whole entrant is in the tooltip. */
  name: string;
  clocks: Clocks;
  clocksAt: number;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  statsLayout: StatsLayout;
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

  const shown = shownOf(analysis, ponder);
  const best = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank)[0] : undefined;
  const stats = [
    { text: (best && formatCp(best.score, shown!.color)) || 'cp –', strong: true },
    { text: (best && formatWdl(best.score, shown!.color)) || 'wdl –' },
    { text: `nps ${count(best?.nps)}`, title: `nodes ${count(best?.nodes)}` },
    { text: `depth ${best?.depth ?? '–'}/${best?.selDepth ?? '–'}` },
  ];

  return (
    <div
      className={cn(
        'player-bar flex h-[4.125rem] min-w-0 flex-1 items-center gap-x-2 rounded-lg px-2 py-1',
        mirrored && 'flex-row-reverse',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <div className={cn('min-w-0 flex-1 leading-4', mirrored && 'text-right')}>
        <div className={cn('flex items-center gap-2 leading-6 font-medium', mirrored && 'flex-row-reverse')}>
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
        <div className="text-muted-foreground truncate text-xs" title={competitor.idName ?? undefined}>
          {competitor.idName || competitor.engine}
        </div>
        <div className="text-muted-foreground truncate text-xs" title={competitor.client}>
          {competitor.client}
        </div>
      </div>
      <div
        className={cn(
          'shrink-0 overflow-hidden tabular-nums whitespace-nowrap',
          statsLayout === 'rows'
            ? 'flex w-[5.25rem] flex-col text-[10px] leading-[0.875rem]'
            : 'grid w-[10.5rem] grid-cols-[auto_auto] gap-x-2 text-[11px] leading-5',
          mirrored && statsLayout === 'rows' && 'text-right',
        )}
        aria-label={`${color} engine stats`}
        title={ponder ? `pondering on ${ponder.san}` : undefined}
      >
        {(statsLayout === 'rows' ? stats : [stats[0], stats[2], stats[1], stats[3]]).map((stat) => (
          <span
            key={stat.text.split(' ')[0]}
            className={cn('truncate', stat.strong ? 'font-semibold' : 'text-muted-foreground')}
            title={stat.title}
          >
            {stat.text}
          </span>
        ))}
      </div>
      <div className="flex shrink-0 flex-col items-center gap-0.5">
        <div
          className={cn(
            'rounded-md px-2 py-0.5 font-mono text-xl tabular-nums',
            running ? 'bg-info-strong text-info-foreground' : 'bg-muted',
          )}
          aria-label={`${color} clock`}
        >
          {formatClock(ms)}
        </div>
        {budget != null && (
          <span
            className="text-muted-foreground font-mono text-[10px] leading-3 tabular-nums"
            title="Tolerance budget left: how much later than its engine's own time this side may report a move"
            aria-label={`${color} tolerance budget`}
          >
            ±{(budget / 1000).toFixed(2)} s
          </span>
        )}
      </div>
    </div>
  );
}

/**
 * A side's lines below the board, in the colour of its pieces and half the board's width: two lines a row, as
 * many rows as the most lines the game had need (MultiPV 1 or 2 one row, 3 or 4 two, ...), all the same small
 * size, each cut where it overflows. The score is coloured like the line's arrow (best, good, bad), in a shade
 * that reads on the bar's colour. While the engine ponders, its
 * ponder analysis, marked.
 */
export function EngineLines({
  color,
  analysis,
  ponder,
  startFen,
  slots,
}: {
  color: Color;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  startFen: string;
  slots: number;
}) {
  const shown = shownOf(analysis, ponder);
  const lines = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank).slice(0, slots) : [];
  const marks = kinds(shown);
  const rows = lineRows(slots);
  return (
    <div
      className={cn(
        'player-bar min-w-0 flex-1 rounded-lg px-2 py-1 text-xs leading-5',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      style={{ height: `calc(${rows} * 1.25rem + 0.625rem)` }}
      aria-label={`${color} lines`}
    >
      {lines.length === 0 ? (
        <p className="text-muted-foreground truncate">{ponder ? `pondering on ${ponder.san}` : 'No analysis.'}</p>
      ) : (
        <div className={cn('grid gap-x-3', slots > 1 ? 'grid-cols-2' : 'grid-cols-1')}>
          {lines.map((line, index) => {
            const text = numberedLine(line.san, startFen, shown!.ply);
            return (
              <div key={line.rank} className="flex min-w-0 gap-1.5 whitespace-nowrap" title={text}>
                <span className="shrink-0 font-semibold tabular-nums" style={{ color: `var(--line-${marks.get(line.rank) ?? 'bad'})` }}>
                  {formatScore(line.score, shown!.color) || '–'}
                </span>
                {index === 0 && ponder && (
                  <span className="text-warning shrink-0" title={`pondering on ${ponder.san}`}>
                    (ponder {ponder.san})
                  </span>
                )}
                <span className="truncate">{text}</span>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
