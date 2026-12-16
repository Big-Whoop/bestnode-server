import { cn } from '@/lib/utils';

const CARD = 'bg-card text-card-foreground max-w-[90%] rounded-md border border-border text-center shadow-md';

/**
 * Over an ended game's board, in its middle: the result in large letters and, below it, why the game ended in the
 * server's words. The live boards (F26) and the game page show the same card; the board under it is dimmed by its
 * owner. With onHide the card is a button that takes it away, so that the final position can be seen.
 */
export function EndOverlay({
  result,
  reason,
  onHide,
  large = false,
}: {
  result: string;
  reason?: string | null;
  onHide?: () => void;
  /** The game page's board: the same card, larger. */
  large?: boolean;
}) {
  const content = (
    <>
      <div className={cn('font-semibold tabular-nums', large ? 'text-3xl' : 'text-lg')}>{result}</div>
      {reason && <div className={cn('text-muted-foreground', large ? 'mt-1 text-sm' : 'text-[11px]')}>{reason}</div>}
    </>
  );
  return (
    <div className="absolute inset-0 z-[4] flex items-center justify-center" data-end-overlay>
      {onHide ? (
        <button type="button" className={cn(CARD, large ? 'px-6 py-3' : 'px-3 py-1.5', 'cursor-pointer')} title="Hide to see the final position" onClick={onHide}>
          {content}
        </button>
      ) : (
        <div className={cn(CARD, large ? 'px-6 py-3' : 'px-3 py-1.5')}>{content}</div>
      )}
    </div>
  );
}
