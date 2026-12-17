import { t } from '@/lib/i18n';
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
      <Button variant="outline" className={step} onClick={() => select(0)} disabled={ply === 0} aria-label={t('nav.first')} title={t('nav.firstTitle')}>
        |‹
      </Button>
      <Button variant="outline" className={step} onClick={() => select(ply - 1)} disabled={ply === 0} aria-label={t('nav.previous')} title={t('nav.previousTitle')}>
        ‹
      </Button>
      <Button variant="outline" className={step} onClick={() => select(ply + 1)} disabled={ply >= last} aria-label={t('nav.next')} title={t('nav.nextTitle')}>
        ›
      </Button>
      <Button variant="outline" className={step} onClick={() => select(null)} disabled={ply >= last} aria-label={t('nav.last')} title={t('nav.lastTitle')}>
        ›|
      </Button>
      {!follows && running && (
        <Button className="h-8 shrink-0 px-2" onClick={() => select(null)}>
          {t('nav.live')}
        </Button>
      )}
    </div>
  );
}
