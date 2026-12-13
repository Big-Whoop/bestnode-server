import { Button } from '@/components/ui/button';

/**
 * Under the move list: to the start, a move back, a move on, to the last move; while stepping through, back to
 * the live game (or the last move of a finished one).
 */
export function MoveNavigation({
  ply,
  last,
  follows,
  running,
  select,
}: {
  ply: number;
  last: number;
  follows: boolean;
  running: boolean;
  select: (ply: number | null) => void;
}) {
  const step = 'h-8 min-w-0 flex-1 px-1.5 font-mono';
  return (
    <div className="flex shrink-0 gap-1">
      <Button variant="outline" className={step} onClick={() => select(0)} disabled={ply === 0} aria-label="first move" title="Start (Home)">
        |‹
      </Button>
      <Button variant="outline" className={step} onClick={() => select(ply - 1)} disabled={ply === 0} aria-label="previous move" title="Back (←)">
        ‹
      </Button>
      <Button variant="outline" className={step} onClick={() => select(ply + 1)} disabled={ply >= last} aria-label="next move" title="On (→)">
        ›
      </Button>
      <Button variant="outline" className={step} onClick={() => select(null)} disabled={ply >= last} aria-label="last move" title="Last move (End)">
        ›|
      </Button>
      {!follows && running && (
        <Button className="h-8 shrink-0 px-2" onClick={() => select(null)}>
          Live
        </Button>
      )}
    </div>
  );
}
