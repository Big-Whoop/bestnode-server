import { t } from '@/lib/i18n';
import { useRef, useState } from 'react';
import { StaticBoard } from '@/components/StaticBoard';
import type { Color } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * "(view)" behind the mode of a game from a FEN: opens the start position in a dialog, as a board 28.8rem wide (60 %
 * more than the first 18rem, Peter 2026-12-14) but never wider or taller than the window allows, its FEN below with
 * a copy symbol that shows when the FEN is on the clipboard, and an × to close it at the top right (Escape closes it
 * too). The FEN wraps after a rank or between its fields, not inside a rank.
 */
export function StartPosition({
  fen,
  orientation,
  label = t('start.view'),
  title = t('start.title'),
  bare = false,
}: {
  fen: string;
  orientation: Color;
  /** The button's text. */
  label?: string;
  /** The dialog's heading, such as "Chess960 #12" (F14). */
  title?: string;
  /** Without the parentheses around the button. */
  bare?: boolean;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [copied, setCopied] = useState<'yes' | 'failed' | null>(null);
  const [open, setOpen] = useState(false);

  const copy = () => {
    // The clipboard is there only in a secure context (https or localhost); the FEN stays selectable without it.
    if (!navigator.clipboard) {
      setCopied('failed');
      return;
    }
    navigator.clipboard.writeText(fen).then(
      () => setCopied('yes'),
      () => setCopied('failed'),
    );
  };

  return (
    <>
      {/* "(view)" stays on one line */}
      <span className="whitespace-nowrap">
        {!bare && '('}
        <button
          type="button"
          className="text-info underline-offset-2 hover:underline"
          onClick={() => {
            setOpen(true);
            setCopied(null);
            dialog.current?.showModal();
          }}
        >
          {label}
        </button>
        {!bare && ')'}
      </span>
      <dialog
        ref={dialog}
        className="bg-card text-card-foreground m-auto max-h-[90dvh] max-w-[90vw] overflow-auto rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70"
        onClose={() => setOpen(false)}
        aria-label={title}
      >
        {/* The board is as wide as this box; 7rem leaves the heading, up to three FEN lines and the padding inside 90dvh. */}
        <div className="flex w-[min(28.8rem,calc(90vw-1.5rem),calc(90dvh-7rem))] min-w-[12rem] flex-col gap-2 p-3">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold">{title}</h2>
            <button
              type="button"
              className="text-muted-foreground hover:bg-muted hover:text-foreground -mr-1 rounded px-1.5 text-lg leading-6"
              onClick={() => dialog.current?.close()}
              aria-label={t('common.close')}
              title={t('common.close')}
            >
              ×
            </button>
          </div>
          {open && <StaticBoard fen={fen} orientation={orientation} />}
          <div className="flex items-start gap-1.5">
            <p className="min-w-0 flex-1 font-mono text-xs leading-4 [overflow-wrap:anywhere] select-all">{breakable(fen)}</p>
            <button
              type="button"
              onClick={copy}
              className={cn(
                'hover:bg-muted flex shrink-0 items-center gap-1 rounded px-1 text-xs',
                copied === 'yes' ? 'text-success' : copied === 'failed' ? 'text-danger' : 'text-muted-foreground hover:text-foreground',
              )}
              aria-label={t('start.copy')}
              title={t('start.copy')}
            >
              {copied === 'yes' ? <CheckIcon /> : <CopyIcon />}
              {copied === 'yes' ? t('start.copied') : copied === 'failed' ? t('start.copyFailed') : null}
            </button>
          </div>
        </div>
      </dialog>
    </>
  );
}

/** The FEN with a break opportunity after every "/", so that a line ends after a rank (spaces already allow one). */
function breakable(fen: string) {
  return fen.split('/').map((part, i, parts) => (
    <span key={i}>
      {part}
      {i < parts.length - 1 && (
        <>
          /<wbr />
        </>
      )}
    </span>
  ));
}

function CopyIcon() {
  return (
    <svg viewBox="0 0 16 16" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
      <rect x="5.5" y="5.5" width="8" height="8.5" rx="1.5" />
      <path d="M10.5 3.5v-.5a1.5 1.5 0 0 0-1.5-1.5H4A1.5 1.5 0 0 0 2.5 3v6A1.5 1.5 0 0 0 4 10.5h.5" />
    </svg>
  );
}

function CheckIcon() {
  return (
    <svg viewBox="0 0 16 16" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="1.75" aria-hidden="true">
      <path d="M3 8.5l3 3 7-7" />
    </svg>
  );
}
