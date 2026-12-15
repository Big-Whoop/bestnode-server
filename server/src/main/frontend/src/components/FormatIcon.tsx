import type { ReactNode } from 'react';
import type { Format } from '@/lib/types';

/**
 * A pictogram of a tournament format in the text colour (F40): everyone meets everyone, challengers meet a field, or a
 * Swiss's rounds, where each round pairs neighbours in the score order anew (F36).
 */
export function FormatIcon({ format, className }: { format: Format; className?: string }) {
  const dot = (x: number, y: number, large = false) => <circle key={`d${x}-${y}`} cx={x} cy={y} r={large ? 3.2 : 2.6} fill="currentColor" />;
  const line = (x1: number, y1: number, x2: number, y2: number) => (
    <line key={`l${x1}-${y1}-${x2}-${y2}`} x1={x1} y1={y1} x2={x2} y2={y2} stroke="currentColor" strokeWidth={1.2} opacity={0.6} />
  );
  let body: ReactNode;
  if (format === 'round-robin') {
    const points = [
      [20, 5],
      [34, 15],
      [29, 31],
      [11, 31],
      [6, 15],
    ];
    body = (
      <>
        {points.flatMap((a, i) => points.slice(i + 1).map((b) => line(a[0], a[1], b[0], b[1])))}
        {points.map(([x, y]) => dot(x, y))}
      </>
    );
  } else if (format === 'swiss') {
    // three rounds left to right, four entries each, paired anew in every round: each pair joined by an arc
    const columns = [7, 20, 33];
    const rows = [5, 13, 21, 29];
    const pairs = [
      [
        [0, 1],
        [2, 3],
      ],
      [
        [0, 2],
        [1, 3],
      ],
      [
        [0, 3],
        [1, 2],
      ],
    ];
    const arc = (x: number, a: number, b: number, bend: number) => (
      <path
        key={`a${x}-${a}-${b}`}
        d={`M ${x} ${rows[a]} Q ${x + bend} ${(rows[a] + rows[b]) / 2} ${x} ${rows[b]}`}
        fill="none"
        stroke="currentColor"
        strokeWidth={1.2}
        opacity={0.6}
      />
    );
    body = (
      <>
        {columns.flatMap((x, round) => pairs[round].map(([a, b], index) => arc(x, a, b, (index === 0 ? 1 : -1) * (3 + 2.5 * (b - a)))))}
        {columns.flatMap((x) => rows.map((y) => dot(x, y)))}
      </>
    );
  } else {
    const field = [6, 14, 22, 30];
    body = (
      <>
        {field.map((y) => line(8, 18, 34, y))}
        {dot(8, 18, true)}
        {field.map((y) => dot(34, y))}
      </>
    );
  }
  return (
    <svg viewBox="0 0 40 36" className={className} aria-hidden="true">
      {body}
    </svg>
  );
}
