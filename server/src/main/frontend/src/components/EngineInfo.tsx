import { count } from '@/components/AnalysisPanel';
import { numberedLine } from '@/lib/positions';
import { formatCp, formatWdl } from '@/lib/score';
import type { Analysis, PonderView } from '@/lib/types';

/**
 * A side's engine, compact: the best line's score and moves (the whole line numbered as tooltip), win, draw
 * and loss chances when the engine reports them, depth and speed. One row each, cut where it overflows. While the engine ponders, its ponder analysis.
 */
export function EngineInfo({
  analysis,
  ponder,
  startFen,
}: {
  analysis: Analysis | null;
  ponder?: PonderView | null;
  startFen: string;
}) {
  const shown = ponder ? ponder.analysis : analysis;
  const best = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank)[0] : undefined;
  const rows: { text: string; title?: string; strong?: boolean }[] = best
    ? [
        {
          text: `${formatCp(best.score, shown!.color) || 'cp –'}: ${best.san.join(', ')}`,
          title: numberedLine(best.san, startFen, shown!.ply),
          strong: true,
        },
        ...(best.score?.wdl ? [{ text: formatWdl(best.score, shown!.color) }] : []),
        { text: `depth ${best.depth ?? '–'}/${best.selDepth ?? '–'}${ponder ? ` · ponder ${ponder.san}` : ''}` },
        { text: `nps ${count(best.nps)}` },
      ]
    : [{ text: 'No analysis.' }];
  return (
    <div className="flex flex-col text-xs leading-5 tabular-nums">
      {rows.map((row, index) => (
        <div
          key={index}
          title={row.title}
          className={row.strong ? 'overflow-hidden font-medium whitespace-nowrap' : 'text-muted-foreground overflow-hidden whitespace-nowrap'}
        >
          {row.text}
        </div>
      ))}
    </div>
  );
}
