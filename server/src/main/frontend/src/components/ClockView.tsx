import { type ReactNode, useEffect, useState } from 'react';
import { formatClock, remaining } from '@/lib/clock';
import type { Clocks, Color, Competitor } from '@/lib/types';
import { detailOf, entrantOf } from '@/lib/names';
import { cn } from '@/lib/utils';

/**
 * A side's bar in the colour of its pieces: its engine, the given controls between name and clock, and its
 * clock; the running one ticks every 100 ms and its bar pulses gently. On a narrow screen the controls go to a
 * row of their own.
 */
export function ClockView({
  color,
  competitor,
  name,
  clocks,
  clocksAt,
  children,
}: {
  color: Color;
  competitor: Competitor;
  /** The side's short name; the whole entrant is in the tooltip. */
  name: string;
  clocks: Clocks;
  clocksAt: number;
  children?: ReactNode;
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
  return (
    <div
      className={cn(
        'player-bar flex flex-wrap items-center justify-between gap-x-3 gap-y-1 rounded-lg px-2 py-1 sm:flex-nowrap',
        color === 'white' ? 'player-bar-white' : 'player-bar-black',
      )}
      data-turn={running || undefined}
    >
      <div className="min-w-0 flex-1 sm:flex-initial">
        <div className="flex items-center gap-2 font-medium">
          <span
            className={cn(
              'inline-block h-3 w-3 shrink-0 rounded-full border border-border',
              color === 'white' ? 'bg-white' : 'bg-neutral-900',
            )}
          />
          <span className="truncate" title={entrantOf(competitor)}>
            {name}
          </span>
        </div>
        <div className="text-muted-foreground truncate text-xs">{detailOf(competitor.idName, competitor.client)}</div>
      </div>
      {children && (
        <div className="order-last flex w-full flex-wrap items-center gap-2 sm:order-none sm:w-auto sm:flex-1 sm:justify-center">
          {children}
        </div>
      )}
      <div
        className={cn(
          'rounded-md px-2 py-1 font-mono text-xl tabular-nums',
          running ? 'bg-primary text-primary-foreground' : 'bg-muted',
          running && ms < 10_000 && 'bg-red-600 text-white',
        )}
        aria-label={`${color} clock`}
      >
        {formatClock(ms)}
      </div>
    </div>
  );
}
