import { useEffect, useRef } from 'react';
import uPlot from 'uplot';
import 'uplot/dist/uPlot.min.css';
import type { EvalPoint } from '@/lib/gameState';

/** Each engine's evaluation per move, from White's view, ±10 pawns; a click goes to the move. */
export function EvalGraph({
  points,
  shownPly,
  onSelect,
}: {
  points: EvalPoint[];
  shownPly: number;
  onSelect: (ply: number) => void;
}) {
  const host = useRef<HTMLDivElement>(null);
  const plot = useRef<uPlot | null>(null);
  const select = useRef(onSelect);
  select.current = onSelect;
  const shown = useRef(shownPly);
  shown.current = shownPly;

  useEffect(() => {
    const element = host.current;
    if (!element) {
      return undefined;
    }
    const styles = getComputedStyle(document.documentElement);
    const axis = { stroke: styles.getPropertyValue('--color-muted-foreground').trim() || '#888', grid: { stroke: 'rgba(128,128,128,0.15)' } };
    const options: uPlot.Options = {
      width: element.clientWidth,
      height: 140,
      legend: { show: false },
      cursor: { y: false, points: { size: 6 } },
      scales: { x: { time: false }, y: { range: [-10, 10] } },
      axes: [{ ...axis }, { ...axis, size: 32 }],
      series: [
        {},
        { label: 'White', stroke: '#9ca3af', width: 2, spanGaps: true, points: { show: false } },
        { label: 'Black', stroke: '#1f2937', width: 2, spanGaps: true, points: { show: false } },
      ],
      hooks: {
        draw: [
          (u) => {
            const ctx = u.ctx;
            const zero = u.valToPos(0, 'y', true);
            ctx.save();
            ctx.strokeStyle = 'rgba(128,128,128,0.6)';
            ctx.beginPath();
            ctx.moveTo(u.bbox.left, zero);
            ctx.lineTo(u.bbox.left + u.bbox.width, zero);
            ctx.stroke();
            if (shown.current > 0) {
              const x = u.valToPos(shown.current, 'x', true);
              ctx.strokeStyle = 'rgba(37,99,235,0.8)';
              ctx.beginPath();
              ctx.moveTo(x, u.bbox.top);
              ctx.lineTo(x, u.bbox.top + u.bbox.height);
              ctx.stroke();
            }
            ctx.restore();
          },
        ],
      },
    };
    const created = new uPlot(options, [[], [], []], element);
    plot.current = created;
    const onClick = () => {
      const index = created.cursor.idx;
      if (index != null) {
        select.current(created.data[0][index] as number);
      }
    };
    created.over.addEventListener('click', onClick);
    const resize = new ResizeObserver(() => created.setSize({ width: element.clientWidth, height: 140 }));
    resize.observe(element);
    return () => {
      resize.disconnect();
      created.destroy();
      plot.current = null;
    };
  }, []);

  useEffect(() => {
    plot.current?.setData([
      points.map((point) => point.ply),
      points.map((point) => point.white),
      points.map((point) => point.black),
    ]);
  }, [points]);

  useEffect(() => {
    plot.current?.redraw(false);
  }, [shownPly]);

  return <div ref={host} className="w-full" aria-label="evaluation graph" />;
}
