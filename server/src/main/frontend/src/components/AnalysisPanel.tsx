import { PALETTE } from '@/lib/arrows';
import { numberedLine } from '@/lib/positions';
import { formatScore } from '@/lib/score';
import type { Analysis, Competitor } from '@/lib/types';

function count(value: number | null | undefined): string {
  if (value == null) {
    return '–';
  }
  if (value >= 1_000_000_000) {
    return `${(value / 1_000_000_000).toFixed(1)}G`;
  }
  if (value >= 1_000_000) {
    return `${(value / 1_000_000).toFixed(1)}M`;
  }
  if (value >= 1_000) {
    return `${(value / 1_000).toFixed(1)}k`;
  }
  return String(value);
}

/** An engine's lines: score from White's view, depth, nodes, speed and the PV with move numbers. */
export function AnalysisPanel({
  competitor,
  analysis,
  live,
  startFen,
}: {
  competitor: Competitor;
  analysis: Analysis | null;
  live: boolean;
  startFen: string;
}) {
  const lines = analysis ? [...analysis.lines].sort((a, b) => a.rank - b.rank) : [];
  return (
    <section className="min-w-0 text-sm">
      <h3 className="mb-1 flex items-center gap-2 font-medium">
        {competitor.engine}
        {live && <span className="rounded bg-red-600 px-1.5 text-[10px] font-semibold text-white uppercase">live</span>}
      </h3>
      {lines.length === 0 && <p className="text-muted-foreground">No analysis.</p>}
      {lines.map((line) => (
        <div key={line.rank} className="mb-1 flex gap-2">
          <span className="mt-1.5 h-2.5 w-2.5 shrink-0 rounded-full" style={{ background: PALETTE[(line.rank - 1) % PALETTE.length] }} />
          <div className="min-w-0">
            <div className="flex flex-wrap gap-x-3 tabular-nums">
              <span className="font-semibold">{formatScore(line.score, analysis!.color) || '–'}</span>
              <span className="text-muted-foreground">
                d {line.depth ?? '–'}/{line.selDepth ?? '–'}
              </span>
              <span className="text-muted-foreground">n {count(line.nodes)}</span>
              <span className="text-muted-foreground">{count(line.nps)} nps</span>
            </div>
            <p className="text-muted-foreground break-words">{numberedLine(line.san, startFen, analysis!.ply)}</p>
          </div>
        </div>
      ))}
    </section>
  );
}
