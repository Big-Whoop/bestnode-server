import { type ReactNode, useEffect, useRef } from 'react';

const dialogClass =
  'bg-card text-card-foreground m-auto w-[min(28rem,calc(100vw-2rem))] rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70';

/** A modal dialog, open while it is rendered; Escape does what `onCancel` does instead of closing it. */
export function Modal({ label, onCancel, children }: { label: string; onCancel: () => void; children: ReactNode }) {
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
      className={dialogClass}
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
