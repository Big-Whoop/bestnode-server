import { Chessground } from '@lichess-org/chessground';
import type { Api } from '@lichess-org/chessground/api';
import { useEffect, useRef } from 'react';
import type { Color } from '@/lib/types';

/** A board that only shows one position, as large as its host. */
export function StaticBoard({ fen, orientation }: { fen: string; orientation: Color }) {
  const element = useRef<HTMLDivElement>(null);
  const api = useRef<Api | null>(null);

  useEffect(() => {
    if (element.current) {
      api.current = Chessground(element.current, {
        fen,
        orientation,
        viewOnly: true,
        coordinates: true,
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
    <div className="board-host aspect-square w-full">
      <div ref={element} className="h-full w-full" />
    </div>
  );
}
