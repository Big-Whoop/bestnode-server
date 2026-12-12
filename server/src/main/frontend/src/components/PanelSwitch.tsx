/**
 * The bar between the moves and the tournament: it shows which of the two is wide and swaps them. The chevron
 * points the way the bar will move.
 */
export function PanelSwitch({ wide, onSwap }: { wide: 'moves' | 'tournament'; onSwap: () => void }) {
  const label = wide === 'tournament' ? 'Show the moves wide' : 'Show the tournament wide';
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
