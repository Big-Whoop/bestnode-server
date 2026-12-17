import { t } from '@/lib/i18n';
import { type CSSProperties, type ReactNode, useLayoutEffect, useRef, useState } from 'react';
import { Card } from '@/components/ui/card';
import { useKeptScroll } from '@/lib/useKeptScroll';
import { cn } from '@/lib/utils';

/** A flag kept for the browser under `key`, such as whether a list is folded. */
export function useStoredFlag(key: string, initial: boolean): [boolean, (value: boolean) => void] {
  const [value, setValue] = useState(() => {
    const stored = window.localStorage.getItem(key);
    return stored == null ? initial : stored === 'true';
  });
  const set = (next: boolean) => {
    window.localStorage.setItem(key, String(next));
    setValue(next);
  };
  return [value, set];
}

/**
 * The lists of the game page's tournament column (Peter, 2026-12-14): one under the other, they share the height down
 * to the bottom edge, and each scrolls on its own. A list takes no more than its content needs, the other the rest;
 * when both need more, each gets half. Folded, a list is only its header and leaves the other all of it.
 */
export function SharedLists({ children }: { children: ReactNode }) {
  return <div className="shared-lists flex flex-col gap-3">{children}</div>;
}

/**
 * A list of {@link SharedLists}: a header with a chevron button that folds it and its title, the header's own controls beside it, and
 * the content scrolling below. `scrollKey` keeps its scroll position when another game of the tournament is opened.
 */
export function SharedList({
  title,
  name,
  controls,
  open,
  onOpen,
  scrollKey,
  className,
  children,
}: {
  title: ReactNode;
  /** What the list is, for the fold button's name: "the standings". */
  name: string;
  controls?: ReactNode;
  open: boolean;
  onOpen: (open: boolean) => void;
  scrollKey: string | null;
  className?: string;
  children: ReactNode;
}) {
  const header = useRef<HTMLDivElement>(null);
  const content = useRef<HTMLDivElement>(null);
  const kept = useKeptScroll(open ? scrollKey : null);
  // the height the list would need unscrolled: no more than that, so the other list gets the rest (index.css)
  const [needed, setNeeded] = useState<number | null>(null);
  useLayoutEffect(() => {
    if (!open || !header.current || !content.current) {
      return undefined;
    }
    const measure = () => {
      const head = header.current?.offsetHeight ?? 0;
      const body = content.current?.offsetHeight ?? 0;
      // a hidden column (folded away) measures nothing: keep the last height rather than shrink to nothing
      if (head > 0 || body > 0) {
        setNeeded(Math.ceil(head + body + 2));
      }
    };
    const observer = new ResizeObserver(measure);
    observer.observe(header.current);
    observer.observe(content.current);
    measure();
    return () => observer.disconnect();
  }, [open]);
  const label = open ? t('list.fold', { name }) : t('list.unfold', { name });
  return (
    <Card
      className={cn('shared-list flex flex-col', className)}
      data-open={open ? 'yes' : 'no'}
      style={open && needed != null ? ({ maxHeight: needed, '--needed': `${needed}px` } as CSSProperties) : undefined}
    >
      <div ref={header} className={cn('flex shrink-0 flex-wrap items-center justify-between gap-x-2 gap-y-1 px-3 py-2', open && 'border-b border-border')}>
        <div className="flex min-w-0 items-start gap-1">
          <button
            type="button"
            onClick={() => onOpen(!open)}
            title={label}
            aria-label={label}
            aria-expanded={open}
            className="hover:text-foreground text-muted-foreground -ml-1 mt-0.5 shrink-0 rounded-sm focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none"
          >
            <svg viewBox="0 0 16 16" className={cn('h-5 w-5 transition-transform', !open && '-rotate-90')} aria-hidden="true">
              <path d="M3 5.5 L8 10.5 L13 5.5" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" strokeLinejoin="round" />
            </svg>
          </button>
          {title}
        </div>
        {controls && <div className="flex flex-wrap items-center gap-2">{controls}</div>}
      </div>
      {open && (
        <div ref={kept} className="shared-list-body min-h-0 flex-1 overflow-y-auto">
          <div ref={content}>{children}</div>
        </div>
      )}
    </Card>
  );
}
