import type { ReactNode } from 'react';

/** A pictogram of a tournament format in the text colour (F40): everyone meets everyone, or challengers meet a field. */
export function FormatIcon({ format, className }: { format: 'round-robin' | 'gauntlet'; className?: string }) {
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
