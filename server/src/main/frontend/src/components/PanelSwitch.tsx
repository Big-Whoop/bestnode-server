import { t } from '@/lib/i18n';

/**
 * The bar between the moves and the tournament: it shows which of the two is wide and swaps them. The chevron
 * points the way the bar will move.
 */
export function PanelSwitch({ wide, onSwap }: { wide: 'moves' | 'tournament'; onSwap: () => void }) {
  const label = wide === 'tournament' ? t('panel.movesWide') : t('panel.tournamentWide');
  return (
    <button
      type="button"
      onClick={onSwap}
      title={label}
      aria-label={label}
      className="group bg-muted/60 text-muted-foreground hover:bg-primary/15 hover:text-foreground flex w-5 items-center justify-center self-stretch rounded-md border border-border transition-colors"
    >
      <svg viewBox="0 0 8 16" className="h-6 w-2.5" aria-hidden="true">
        <path
          d={wide === 'tournament' ? 'M2 2 L6 8 L2 14' : 'M6 2 L2 8 L6 14'}
          fill="none"
          stroke="currentColor"
          strokeWidth="1.6"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
    </button>
  );
}

/** Where the switch bar stands in a window too narrow for one wide column (see FOLDED in GamePage). */
export type Fold = 'left' | 'middle' | 'right';

const FOLDS: Fold[] = ['left', 'middle', 'right'];

/**
 * The switch bar where the window is too narrow for a wide column: between the compact middle and tournament,
 * or moved beside the board (the middle folded away) or to the right edge (the tournament folded away). Its two
 * chevrons move it one step either way.
 */
export function FoldSwitch({ fold, onFold }: { fold: Fold; onFold: (fold: Fold) => void }) {
  const at = FOLDS.indexOf(fold);
  const step = (by: number, label: string, path: string) => {
    const target = FOLDS[at + by];
    return (
      <button
        type="button"
        disabled={target == null}
        onClick={() => target && onFold(target)}
        title={label}
        aria-label={label}
        className="hover:bg-primary/15 hover:text-foreground flex h-8 w-full items-center justify-center rounded-sm disabled:pointer-events-none disabled:opacity-30"
      >
        <svg viewBox="0 0 8 16" className="h-5 w-2" aria-hidden="true">
          <path d={path} fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
      </button>
    );
  };
  return (
    <div className="bg-muted/60 text-muted-foreground flex w-5 flex-col items-center justify-center gap-1 self-stretch rounded-md border border-border">
      {step(-1, fold === 'right' ? t('panel.showTournament') : t('panel.hideInfo'), 'M6 2 L2 8 L6 14')}
      {step(1, fold === 'left' ? t('panel.showInfo') : t('panel.hideTournament'), 'M2 2 L6 8 L2 14')}
    </div>
  );
}
