import { useRef, useState } from 'react';
import { StaticBoard } from '@/components/StaticBoard';
import { Button } from '@/components/ui/button';
import type { Color } from '@/lib/types';

/**
 * The start position, behind "Start:" in the game's info box: Copy FEN puts the FEN on the clipboard, View as
 * board opens it as a board three times the size the miniature had, with the FEN below it, in a dialog.
 */
export function StartPosition({ fen, orientation }: { fen: string; orientation: Color }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [copied, setCopied] = useState<'yes' | 'failed' | null>(null);
  const [open, setOpen] = useState(false);

  const copy = () => {
    // The clipboard is there only in a secure context (https or localhost); without it the dialog shows the FEN.
    if (!navigator.clipboard) {
      setCopied('failed');
      return;
    }
    navigator.clipboard.writeText(fen).then(
      () => setCopied('yes'),
      () => setCopied('failed'),
    );
  };
  const small = 'h-6 px-2 text-xs';

  return (
    <>
      <span className="flex flex-wrap items-center gap-1">
        <Button variant="outline" className={small} onClick={copy} onMouseLeave={() => setCopied(null)} title={fen}>
          {copied === 'yes' ? 'Copied' : copied === 'failed' ? 'Copy failed' : 'Copy FEN'}
        </Button>
        <Button
          variant="outline"
          className={small}
          onClick={() => {
            setOpen(true);
            dialog.current?.showModal();
          }}
        >
          View as board
        </Button>
      </span>
      <dialog
        ref={dialog}
        className="bg-card text-card-foreground m-auto max-w-[90vw] rounded-lg border border-border p-0 shadow-lg backdrop:bg-background/70"
        onClose={() => setOpen(false)}
        aria-label="Start position"
      >
        <div className="flex w-[min(18rem,calc(90vw-1.5rem))] flex-col gap-2 p-3">
          <h2 className="text-sm font-semibold">Start position</h2>
          {open && <StaticBoard fen={fen} orientation={orientation} />}
          <p className="font-mono text-[11px] leading-4 break-all select-all">{fen}</p>
          <div className="flex justify-end">
            <Button className="h-8" onClick={() => dialog.current?.close()} autoFocus>
              Close
            </Button>
          </div>
        </div>
      </dialog>
    </>
  );
}
