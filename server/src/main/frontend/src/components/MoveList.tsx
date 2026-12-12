import { useEffect, useRef } from 'react';
import { moveNumber } from '@/lib/positions';
import { formatScore } from '@/lib/score';
import type { MoveView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The moves in SAN with each mover's score and depth; a click shows the position after the move. */
export function MoveList({
  moves,
  startFen,
  shownPly,
  onSelect,
}: {
  moves: MoveView[];
  startFen: string;
  shownPly: number;
  onSelect: (ply: number) => void;
}) {
  const active = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    active.current?.scrollIntoView({ block: 'nearest' });
  }, [shownPly]);
  if (moves.length === 0) {
    return <p className="text-muted-foreground text-sm">No moves yet.</p>;
  }
  return (
    <div className="grid grid-cols-[auto_1fr_1fr] gap-x-2 gap-y-0.5 text-sm">
      {moves.map((move, index) => {
        const { number, color } = moveNumber(startFen, index);
        const best = move.analysis?.lines[0];
        const cells = [];
        if (color === 'white' || index === 0) {
          cells.push(
            <span key={`n${move.ply}`} className="text-muted-foreground text-right tabular-nums">
              {number}.
            </span>,
          );
          if (color === 'black') {
            cells.push(<span key="gap" />);
          }
        }
        cells.push(
          <button
            key={move.ply}
            ref={move.ply === shownPly ? active : undefined}
            type="button"
            onClick={() => onSelect(move.ply)}
            className={cn(
              'flex items-baseline justify-between gap-1 rounded px-1 text-left hover:bg-muted',
              move.ply === shownPly && 'bg-primary/15 font-semibold',
            )}
          >
            <span>{move.san}</span>
            {best && (
              <span className="text-muted-foreground text-xs tabular-nums">
                {formatScore(best.score, move.analysis!.color)}
                {best.depth != null && `/${best.depth}`}
              </span>
            )}
          </button>,
        );
        return cells;
      })}
    </div>
  );
}
