import { cn } from '@/lib/utils';

export function Switch({
  checked,
  onCheckedChange,
  label,
  small = false,
  className,
  ariaLabel,
}: {
  checked: boolean;
  onCheckedChange: (checked: boolean) => void;
  label: string;
  /** A smaller switch with text-xs, for rows that are short of room. */
  small?: boolean;
  className?: string;
  /** The switch's name for screen readers when the label is empty. */
  ariaLabel?: string;
}) {
  return (
    <label className={cn('inline-flex cursor-pointer items-center select-none', small ? 'gap-1.5 text-xs' : 'gap-2 text-sm', className)}>
      <button
        type="button"
        role="switch"
        aria-checked={checked}
        aria-label={ariaLabel}
        onClick={() => onCheckedChange(!checked)}
        className={cn(
          'relative inline-flex shrink-0 items-center rounded-full transition-colors',
          small ? 'h-4 w-7' : 'h-5 w-9',
          checked ? 'bg-primary' : 'bg-muted-foreground/40',
        )}
      >
        <span
          className={cn(
            'bg-background inline-block rounded-full shadow transition-transform',
            small ? 'h-3 w-3' : 'h-4 w-4',
            checked ? (small ? 'translate-x-3.5' : 'translate-x-4') : 'translate-x-0.5',
          )}
        />
      </button>
      {label}
    </label>
  );
}
