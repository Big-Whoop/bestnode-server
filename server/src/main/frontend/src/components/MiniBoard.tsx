import { Chessground } from '@lichess-org/chessground';
import type { Api } from '@lichess-org/chessground/api';
import { useEffect, useRef } from 'react';
import type { Color } from '@/lib/types';

/** A small board that only shows a position; under the pointer or in focus it grows to read it. */
export function MiniBoard({ fen, orientation, label }: { fen: string; orientation: Color; label: string }) {
  const element = useRef<HTMLDivElement>(null);
  const api = useRef<Api | null>(null);

  useEffect(() => {
    if (element.current) {
      api.current = Chessground(element.current, {
        fen,
        orientation,
        viewOnly: true,
        coordinates: false,
        animation: { enabled: false },
        drawable: { enabled: false, visible: false },
      });
    }
    return () => {
      api.current?.destroy();
      api.current = null;
    };
  }, [fen, orientation]);

  return (
    <div className="mini-board-slot">
      <div className="mini-board board-host" tabIndex={0} role="img" aria-label={label} title={label}>
        <div ref={element} className="h-full w-full" />
      </div>
    </div>
  );
}
