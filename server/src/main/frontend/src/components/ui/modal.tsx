import { cn } from '@/lib/utils';
import { type ReactNode, useEffect, useRef } from 'react';

const dialogClass =
  'bg-card text-card-foreground m-auto rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70';

/**
 * A modal dialog, open while it is rendered; Escape does what `onCancel` does instead of closing it. `wide` makes it
 * 34rem instead of 28rem, for two things side by side.
 */
export function Modal({ label, onCancel, wide = false, children }: { label: string; onCancel: () => void; wide?: boolean; children: ReactNode }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const element = dialog.current;
    if (element && !element.open) {
      element.showModal();
      // showModal focuses the first button; Enter should mean the default one.
      element.querySelector<HTMLButtonElement>('[data-default]')?.focus();
    }
    return () => element?.close();
  }, []);
  return (
    <dialog
      ref={dialog}
      className={cn(dialogClass, wide ? 'w-[min(34rem,calc(100vw-2rem))]' : 'w-[min(28rem,calc(100vw-2rem))]')}
      aria-label={label}
      onCancel={(event) => {
        event.preventDefault();
        onCancel();
      }}
    >
      <div className="flex flex-col gap-3 p-4 text-sm">{children}</div>
    </dialog>
  );
}
