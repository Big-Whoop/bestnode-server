import { useEffect, useState } from 'react';
import { formatClock, remaining } from '@/lib/clock';
import type { Clocks, Color, Competitor } from '@/lib/types';
import { cn } from '@/lib/utils';

/** A side's clock with its engine; the running one ticks every 100 ms. */
export function ClockView({
  color,
  competitor,
  clocks,
  clocksAt,
}: {
  color: Color;
  competitor: Competitor;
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
  return (
    <div className="flex items-center justify-between gap-3 py-1">
      <div className="min-w-0">
        <div className="flex items-center gap-2 font-medium">
          <span
            className={cn(
              'inline-block h-3 w-3 shrink-0 rounded-full border border-border',
              color === 'white' ? 'bg-white' : 'bg-neutral-900',
            )}
          />
          <span className="truncate">{competitor.engine}</span>
          <span className="text-muted-foreground truncate text-xs">{competitor.client}</span>
        </div>
        {competitor.idName && <div className="text-muted-foreground truncate text-xs">{competitor.idName}</div>}
      </div>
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
