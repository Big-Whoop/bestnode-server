import { Chessground } from '@lichess-org/chessground';
import type { Api } from '@lichess-org/chessground/api';
import type { Config } from '@lichess-org/chessground/config';
import type { DrawShape } from '@lichess-org/chessground/draw';
import type { Key } from '@lichess-org/chessground/types';
import { useEffect, useRef } from 'react';
import { brushes, type Shape } from '@/lib/arrows';
import type { Color } from '@/lib/types';

/** A board that only shows: no moves by hand, arrows from the analysis. */
export function Board({
  fen,
  orientation,
  turn,
  check,
  lastMove,
  shapes,
}: {
  fen: string;
  orientation: Color;
  turn: Color;
  check: boolean;
  lastMove?: [string, string];
  shapes: Shape[];
}) {
  const element = useRef<HTMLDivElement>(null);
  const api = useRef<Api | null>(null);

  const config: Config = {
    fen,
    orientation,
    turnColor: turn,
    check: check ? turn : false,
    lastMove: lastMove as Key[] | undefined,
    viewOnly: true,
    coordinates: true,
    animation: { enabled: true, duration: 150 },
    drawable: {
      enabled: false,
      visible: true,
      brushes: brushes() as unknown as NonNullable<Config['drawable']>['brushes'],
      autoShapes: shapes as unknown as DrawShape[],
    },
  };

  useEffect(() => {
    if (element.current && !api.current) {
      api.current = Chessground(element.current, config);
    }
    return () => {
      api.current?.destroy();
      api.current = null;
    };
    // The board is created once; later changes go through set().
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  useEffect(() => {
    api.current?.set(config);
  });

  return (
    <div className="board-host aspect-square w-full">
      <div ref={element} className="h-full w-full" />
    </div>
  );
}
