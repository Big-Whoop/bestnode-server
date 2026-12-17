import { t } from '@/lib/i18n';
import { Chessground } from '@lichess-org/chessground';
import type { Api } from '@lichess-org/chessground/api';
import type { Config } from '@lichess-org/chessground/config';
import type { Key } from '@lichess-org/chessground/types';
import { useEffect, useRef } from 'react';
import { EndOverlay } from '@/components/EndOverlay';
import { ARROW_COLORS, geometry, type Arrow } from '@/lib/arrows';
import { cn } from '@/lib/utils';
import type { Color } from '@/lib/types';

/**
 * A board that only shows: no moves by hand, arrows from the analysis drawn over it. With end, the board is dimmed
 * and the result and why the game ended stand over it, as on the live boards.
 */
export function Board({
  fen,
  orientation,
  turn,
  check,
  lastMove,
  arrows,
  end,
}: {
  fen: string;
  orientation: Color;
  turn: Color;
  check: boolean;
  lastMove?: [string, string];
  arrows: Arrow[];
  end?: { result: string; reason?: string | null; onHide?: () => void } | null;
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
    drawable: { enabled: false, visible: false },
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
    <div className="board-host relative aspect-square w-full">
      {/* chessground owns the inner element's classes: the dimming goes on a wrapper */}
      <div className={cn('h-full w-full', end && 'opacity-50')}>
        <div ref={element} className="h-full w-full" />
      </div>
      <svg
        className="pointer-events-none absolute inset-0 z-[3] h-full w-full"
        viewBox="0 0 8 8"
        aria-label={t('game.arrowsLabel')}
      >
        {arrows.map((arrow, index) => {
          const g = geometry(arrow, orientation);
          const color = ARROW_COLORS[arrow.kind];
          return (
            <g key={`${index}-${arrow.orig}${arrow.dest}`} opacity={g.opacity} data-kind={arrow.kind}>
              <line x1={g.x1} y1={g.y1} x2={g.x2} y2={g.y2} style={{ stroke: color }} strokeWidth={g.strokeWidth} />
              <polygon
                points={g.head}
                style={{ fill: color, stroke: color }}
                strokeWidth={g.strokeWidth}
                strokeLinejoin="miter"
              />
            </g>
          );
        })}
      </svg>
      {end && <EndOverlay result={end.result} reason={end.reason} onHide={end.onHide} large />}
    </div>
  );
}
