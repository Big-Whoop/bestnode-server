import { cn } from '@/lib/utils';

/** A row of choices of which one is chosen, as a radio group (F40). */
export function Segments<T extends string>({
  label,
  options,
  value,
  onChange,
  small = false,
  className,
}: {
  /** The group's name for screen readers. */
  label: string;
  options: readonly { value: T; label: string }[];
  value: T;
  onChange: (value: T) => void;
  small?: boolean;
  className?: string;
}) {
  return (
    <div
      role="radiogroup"
      aria-label={label}
      className={cn('inline-flex w-fit flex-wrap rounded-md border border-border bg-background p-0.5', small ? 'text-xs' : 'text-sm', className)}
    >
      {options.map((option) => {
        const chosen = option.value === value;
        return (
          <button
            key={option.value}
            type="button"
            role="radio"
            aria-checked={chosen}
            onClick={() => onChange(option.value)}
            className={cn(
              'rounded px-2.5 py-1 transition-colors focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-2',
              chosen ? 'bg-primary text-primary-foreground font-medium' : 'text-muted-foreground hover:text-foreground',
            )}
          >
            {option.label}
          </button>
        );
      })}
    </div>
  );
}

/** A small rounded choice, such as a template or a quick pick; `active` when it is what the form has now. */
export function Chip({ active = false, onClick, children, title }: { active?: boolean; onClick: () => void; children: React.ReactNode; title?: string }) {
  return (
    <button
      type="button"
      title={title}
      aria-pressed={active}
      onClick={onClick}
      className={cn(
        'inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs transition-colors focus-visible:ring-ring focus-visible:outline-none focus-visible:ring-2',
        active ? 'border-primary bg-primary/15 text-foreground font-medium' : 'border-border hover:bg-muted',
      )}
    >
      {children}
    </button>
  );
}
