import { t } from '@/lib/i18n';
import { cn } from '@/lib/utils';

/**
 * Who stands better and by how much (Peter 2026-12-17), on the live boards and the game page: White's share grows from
 * the left in White's bar colour, Black's from the right in Black's, with a tick at equality.
 */
export function EvalBar({ share, text, dimmed = false, className }: { share: number; text: string | null; dimmed?: boolean; className?: string }) {
  return (
    <div
      className={cn('eval-bar relative shrink-0 overflow-hidden rounded-full', dimmed && 'opacity-50', className)}
      role="meter"
      aria-label={text ? t('boards.evaluation', { value: text }) : t('boards.noEvaluation')}
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={Math.round(share * 100)}
      data-eval-bar
    >
      <div className="eval-bar-white absolute inset-y-0 left-0 transition-[width] duration-500" style={{ width: `${share * 100}%` }} />
      <div className="eval-bar-middle absolute inset-y-0 left-1/2 w-px" />
    </div>
  );
}
