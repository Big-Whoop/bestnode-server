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
import { graphLimit, type ScoreChart } from '@/lib/gameState';
import { cn } from '@/lib/utils';

Chart.register(LineController, LineElement, PointElement, LinearScale, CategoryScale, Filler, Tooltip);

/** A colour of the palette or the theme (index.css); the series are the pieces' colours (enginetournament's GameScore). */
function themeColor(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

/**
 * The value axis's ticks. Lying, every 100 centipawns as enginetournament's axis had, every 200 once the
 * axis reaches beyond ±500. Upright there is room for five only: the limits, their halves and zero.
 */
function valueTicks(limit: number, vertical: boolean): number[] {
  const step = vertical ? limit / 2 : limit > 500 ? 200 : 100;
  const ticks: number[] = [];
  for (let value = -limit; value <= limit; value += step) {
    ticks.push(value);
  }
  return ticks;
}

/** A vertical line at the shown move. */
function shownMarker(shown: { current: number | null }, vertical: boolean): Plugin<'line'> {
  return {
    id: 'shownMove',
    afterDatasetsDraw(chart) {
      const index = shown.current;
      if (index == null) {
        return;
      }
      const { ctx, chartArea } = chart;
      ctx.save();
      ctx.strokeStyle = themeColor('--graph-marker');
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      if (vertical) {
        const y = chart.scales.y.getPixelForValue(index);
        ctx.moveTo(chartArea.left, y);
        ctx.lineTo(chartArea.right, y);
      } else {
        const x = chart.scales.x.getPixelForValue(index);
        ctx.moveTo(x, chartArea.top);
        ctx.lineTo(x, chartArea.bottom);
      }
      ctx.stroke();
      ctx.restore();
    },
  };
}

/**
 * Each engine's evaluation of its moves from White's view, configured as enginetournament's GameScore: a
 * Chart.js line per side, filled to zero in the side's colour. The axis starts at ±100 centipawns and grows
 * in steps of 100 up to ±1000 as the evaluations need it (`graphLimit`). A click goes to the move of the
 * nearest point. `vertical` turns it by 90°: moves downwards, White's advantage to the left, as White's bar
 * is on the left; it then fills its host's height, else it has a fixed height.
 */
export function EvalGraph({
  chart,
  shownPly,
  onSelect,
  vertical = false,
}: {
  chart: ScoreChart;
  shownPly: number;
  onSelect: (ply: number) => void;
  vertical?: boolean;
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
    const text = themeColor('--graph-text');
    const grid = themeColor('--graph-grid');
    const whiteSeries = themeColor('--series-white');
    const blackSeries = themeColor('--series-black');
    const moves = { ticks: { color: text }, grid: { color: grid }, display: true };
    const limit = graphLimit(data.current);
    const value = {
      min: -limit,
      max: limit,
      // upright White's advantage goes left, to White's bar
      reverse: vertical,
      ticks: { color: text, autoSkip: false },
      // Chart.js takes a step size only as a hint; the ticks are set here so that they are exactly these
      // (in the axis's order, so that the reversed axis keeps room for its outer labels)
      afterBuildTicks: (scale: { min: number; ticks: { value: number }[] }) => {
        const ticks = valueTicks(-scale.min, vertical).map((tick) => ({ value: tick }));
        scale.ticks = vertical ? ticks.reverse() : ticks;
      },
      display: true,
      grid: {
        lineWidth: 1,
        color: (context: { tick?: { value: number } }) => (context.tick?.value === 0 ? text : grid),
      },
    };
    const config: ChartConfiguration<'line', (number | null)[], number> = {
      type: 'line',
      data: {
        labels: data.current.moves,
        datasets: [
          {
            label: 'white',
            borderColor: whiteSeries,
            backgroundColor: whiteSeries,
            borderWidth: 2,
            fill: true,
            tension: 0.4,
            data: data.current.white,
          },
          {
            label: 'black',
            borderColor: blackSeries,
            backgroundColor: blackSeries,
            borderWidth: 2,
            fill: true,
            tension: 0.4,
            data: data.current.black,
          },
        ],
      },
      options: {
        animation: { duration: 250 },
        elements: { point: { radius: 0 } },
        // A move without an evaluation (none reached the server) leaves no hole: the line goes on from the
        // move before, as enginetournament's always did.
        spanGaps: true,
        responsive: true,
        maintainAspectRatio: false,
        plugins: {
          legend: { display: false },
          // Every area first, then every line, as enginetournament's Chart.js 2 drew them: where Black's curve
          // stays inside White's area only its line shows; its area shows only where it reaches beyond.
          filler: { drawTime: 'beforeDatasetsDraw' },
        },
        indexAxis: vertical ? 'y' : 'x',
        scales: vertical ? { x: value, y: moves } : { x: moves, y: value },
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
      plugins: [shownMarker(shown, vertical)],
    };
    const created = new Chart(canvas.current, config);
    instance.current = created;
    return () => {
      created.destroy();
      instance.current = null;
    };
  }, [vertical]);

  useEffect(() => {
    const created = instance.current;
    if (!created) {
      return;
    }
    created.data.labels = chart.moves;
    created.data.datasets[0].data = chart.white;
    created.data.datasets[1].data = chart.black;
    const limit = graphLimit(chart);
    const value = created.options.scales?.[vertical ? 'x' : 'y'];
    if (value && value.max !== limit) {
      value.min = -limit;
      value.max = limit;
    }
    created.update();
  }, [chart, vertical]);

  useEffect(() => {
    instance.current?.draw();
  }, [shownPly]);

  return (
    <div
      className={cn('graph-host relative w-full rounded-md p-1', vertical ? 'h-full min-h-32' : 'h-48')}
      aria-label="evaluation graph"
    >
      <canvas ref={canvas} />
    </div>
  );
}
