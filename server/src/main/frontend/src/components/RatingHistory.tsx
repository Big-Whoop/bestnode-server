import { t } from '@/lib/i18n';
import { CategoryScale, Chart, type ChartConfiguration, Filler, LinearScale, LineController, LineElement, PointElement, Tooltip } from 'chart.js';
import { useEffect, useRef } from 'react';
import { formatElo, formatError } from '@/lib/elo';
import { dayText, historySeries, type IdNameMark } from '@/lib/rankings';
import { useTheme } from '@/lib/theme';
import type { HistoryPoint } from '@/lib/types';

Chart.register(LineController, LineElement, PointElement, LinearScale, CategoryScale, Filler, Tooltip);

/** A colour of the palette or the theme (index.css). */
function themeColor(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim();
}

/**
 * A setup's daily rating (F18): one line with its 95 % interval as a band around it, and a point where the engine's
 * `id name` changed. Colours are the theme's: the line in the primary colour, the band in the track colour.
 */
export function RatingHistory({ history, marks }: { history: HistoryPoint[]; marks: IdNameMark[] }) {
  // drawn again in the other theme's colours when the theme changes
  const { theme } = useTheme();
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    if (!canvas.current) {
      return undefined;
    }
    const series = historySeries(history);
    const text = themeColor('--color-muted-foreground');
    const grid = themeColor('--graph-grid');
    const line = themeColor('--color-primary');
    const band = themeColor('--color-track');
    const mark = themeColor('--color-warning');
    const marked = new Map(marks.map((entry) => [entry.index, entry.idName]));
    const config: ChartConfiguration<'line', number[], string> = {
      type: 'line',
      data: {
        labels: series.days.map(dayText),
        datasets: [
          { label: 'upper', order: 1, data: series.upper, borderWidth: 0, pointRadius: 0, backgroundColor: band, fill: '+1' },
          { label: 'lower', order: 1, data: series.lower, borderWidth: 0, pointRadius: 0, fill: false },
          {
            label: 'Elo',
            // Chart.js draws higher orders first: the band below the line
            order: 0,
            data: series.elo,
            borderColor: line,
            backgroundColor: line,
            borderWidth: 2,
            fill: false,
            pointRadius: series.elo.map((_, index) => (marked.has(index) ? 5 : series.elo.length === 1 ? 3 : 0)),
            pointBackgroundColor: series.elo.map((_, index) => (marked.has(index) ? mark : line)),
            pointBorderColor: series.elo.map((_, index) => (marked.has(index) ? mark : line)),
          },
        ],
      },
      options: {
        animation: false,
        responsive: true,
        maintainAspectRatio: false,
        interaction: { mode: 'index', intersect: false },
        plugins: {
          legend: { display: false },
          tooltip: {
            filter: (item) => item.datasetIndex === 2,
            callbacks: {
              label: (item) => {
                const point = history[item.dataIndex];
                const rating = `${formatElo(point.elo)} ${formatError(point.error)} · ${point.games} games`;
                const name = marked.get(item.dataIndex);
                return name ? [rating, `now ${name}`] : rating;
              },
            },
          },
        },
        scales: {
          x: { ticks: { color: text, maxRotation: 0, autoSkip: true, maxTicksLimit: 8 }, grid: { color: grid } },
          y: {
            ticks: { color: text, callback: (value) => formatElo(Number(value)) },
            grid: { color: (context) => (context.tick?.value === 0 ? text : grid) },
          },
        },
      },
    };
    const created = new Chart(canvas.current, config);
    return () => created.destroy();
  }, [history, marks, theme]);
  return (
    <div className="relative h-56 w-full" aria-label={t('rankings.historyLabel')}>
      <canvas ref={canvas} />
    </div>
  );
}
