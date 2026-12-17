import { t } from '@/lib/i18n';
import { useEffect, useRef } from 'react';
import { moveNumber } from '@/lib/positions';
import { formatScore } from '@/lib/score';
import type { MoveView } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * The moves in SAN; a click shows the position after the move. Detailed with each mover's score and depth,
 * compact as a narrow strip of move pairs. Book moves (F19) stand in the muted colour, marked "book".
 */
export function MoveList({
  moves,
  startFen,
  shownPly,
  onSelect,
  compact = false,
}: {
  moves: MoveView[];
  startFen: string;
  shownPly: number;
  onSelect: (ply: number) => void;
  compact?: boolean;
}) {
  const active = useRef<HTMLButtonElement>(null);
  useEffect(() => {
    active.current?.scrollIntoView({ block: 'nearest' });
  }, [shownPly]);
  if (moves.length === 0) {
    return <p className="text-muted-foreground text-sm">{t('moves.none')}</p>;
  }
  return (
    <div className={cn('grid gap-y-0.5 text-sm', compact ? 'grid-cols-[auto_1fr_1fr] gap-x-1' : 'grid-cols-[auto_1fr_1fr] gap-x-2')}>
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
            title={move.book ? t('moves.bookTitle') : undefined}
            data-book={move.book ? '' : undefined}
            className={cn(
              'flex min-w-0 items-baseline justify-between gap-1 rounded px-1 text-left whitespace-nowrap hover:bg-muted',
              // a book move (F19): played by the server from the opening, without a clock or a score
              move.book && 'text-muted-foreground italic',
              move.ply === shownPly && 'bg-primary/15 font-semibold',
            )}
          >
            <span>{move.san}</span>
            {move.book && !compact && <span className="text-muted-foreground text-xs">{t('moves.book')}</span>}
            {best && !move.book && !compact && (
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
