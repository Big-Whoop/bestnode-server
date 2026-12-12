import {
  CategoryScale,
  Chart,
  type ChartConfiguration,
  Filler,
  LinearScale,
  LineController,
  LineElement,
  type Plugin,
  PointElement,
  Tooltip,
} from 'chart.js';
import { useEffect, useRef } from 'react';
import type { ScoreChart } from '@/lib/gameState';

Chart.register(LineController, LineElement, PointElement, LinearScale, CategoryScale, Filler, Tooltip);

/** The series colours: the pieces' (enginetournament's GameScore). */
const WHITE_SERIES = '#ffffff';
const BLACK_SERIES = '#1a1818';

function themeColor(name: string, fallback: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
}

/** A vertical line at the shown move. */
function shownMarker(shown: { current: number | null }): Plugin<'line'> {
  return {
    id: 'shownMove',
    afterDatasetsDraw(chart) {
      const index = shown.current;
      if (index == null) {
        return;
      }
      const { ctx, chartArea } = chart;
      const x = chart.scales.x.getPixelForValue(index);
      ctx.save();
      ctx.strokeStyle = themeColor('--graph-marker', '#2563eb');
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.moveTo(x, chartArea.top);
      ctx.lineTo(x, chartArea.bottom);
      ctx.stroke();
      ctx.restore();
    },
  };
}

/**
 * Each engine's evaluation of its moves from White's view, configured as enginetournament's GameScore: a
 * Chart.js line per side, filled to zero in the side's colour, -500 to 500 centipawns. A click goes to the
 * move of the nearest point.
 */
export function EvalGraph({
  chart,
  shownPly,
  onSelect,
}: {
  chart: ScoreChart;
  shownPly: number;
  onSelect: (ply: number) => void;
}) {
  const canvas = useRef<HTMLCanvasElement>(null);
  const instance = useRef<Chart<'line', (number | null)[], number> | null>(null);
  const data = useRef(chart);
  data.current = chart;
  const select = useRef(onSelect);
  select.current = onSelect;
  const shown = useRef<number | null>(null);
  shown.current = shownPly > 0 ? Math.ceil(shownPly / 2) - 1 : null;

  useEffect(() => {
    if (!canvas.current) {
      return undefined;
    }
    const text = themeColor('--graph-text', '#000');
    const config: ChartConfiguration<'line', (number | null)[], number> = {
      type: 'line',
      data: {
        labels: [],
        datasets: [
          {
            label: 'white',
            borderColor: WHITE_SERIES,
            backgroundColor: WHITE_SERIES,
            borderWidth: 2,
            fill: true,
            tension: 0.4,
            data: [],
          },
          {
            label: 'black',
            borderColor: BLACK_SERIES,
            backgroundColor: BLACK_SERIES,
            borderWidth: 2,
            fill: true,
            tension: 0.4,
            data: [],
          },
        ],
      },
      options: {
        animation: { duration: 250 },
        elements: { point: { radius: 0 } },
        responsive: true,
        maintainAspectRatio: false,
        plugins: { legend: { display: false } },
        scales: {
          x: { ticks: { color: text }, grid: { color: themeColor('--graph-grid', 'rgba(0,0,0,0.1)') }, display: true },
          y: {
            min: -500,
            max: 500,
            ticks: { color: text },
            display: true,
            grid: {
              lineWidth: 1,
              color: (context) => (context.tick?.value === 0 ? text : themeColor('--graph-grid', 'rgba(0,0,0,0.1)')),
            },
          },
        },
        onClick: (event, _elements, created) => {
          const [nearest] = created.getElementsAtEventForMode(event as unknown as Event, 'nearest', { intersect: false }, false);
          if (!nearest) {
            return;
          }
          const plies = nearest.datasetIndex === 0 ? data.current.whitePly : data.current.blackPly;
          const ply = plies[nearest.index];
          if (ply != null) {
            select.current(ply);
          }
        },
      },
      plugins: [shownMarker(shown)],
    };
    const created = new Chart(canvas.current, config);
    instance.current = created;
    return () => {
      created.destroy();
      instance.current = null;
    };
  }, []);

  useEffect(() => {
    const created = instance.current;
    if (!created) {
      return;
    }
    created.data.labels = chart.moves;
    created.data.datasets[0].data = chart.white;
    created.data.datasets[1].data = chart.black;
    created.update();
  }, [chart]);

  useEffect(() => {
    instance.current?.draw();
  }, [shownPly]);

  return (
    <div className="graph-host relative h-56 w-full rounded-md p-1 sm:h-72" aria-label="evaluation graph">
      <canvas ref={canvas} />
    </div>
  );
}
