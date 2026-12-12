import { entrantOf } from '@/lib/names';
import { ARROW_COLORS, kinds } from '@/lib/arrows';
import { numberedLine } from '@/lib/positions';
import { formatScore, formatWdl } from '@/lib/score';
import type { Analysis, Competitor, PonderView } from '@/lib/types';

/** `1.2k`, `3.4M`, `5.6G` or `–`. */
export function count(value: number | null | undefined): string {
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

/**
 * An engine's lines: score from White's view, depth, nodes, speed and the PV with move numbers. While the
 * engine ponders, its analysis of the position after its ponder move is shown instead, marked. Each line
 * takes two text rows, the PV cut to one, and the panel always holds `slots` lines, so it does not jump;
 * more scroll only with `scroll`.
 */
export function AnalysisPanel({
  competitor,
  name,
  analysis,
  ponder,
  live,
  startFen,
  slots,
  scroll = false,
}: {
  competitor: Competitor;
  name: string;
  analysis: Analysis | null;
  ponder?: PonderView | null;
  live: boolean;
  startFen: string;
  slots: number;
  scroll?: boolean;
}) {
  const shown = ponder ? ponder.analysis : analysis;
  const lines = shown ? [...shown.lines].sort((a, b) => a.rank - b.rank) : [];
  const marks = kinds(shown);
  return (
    <section className="min-w-0 text-sm">
      <h3 className="mb-1 flex h-6 items-center gap-2 overflow-hidden font-medium whitespace-nowrap">
        <span className="truncate" title={entrantOf(competitor)}>
          {name}
        </span>
        {live && <span className="rounded bg-blue-600 px-1.5 text-[10px] font-semibold text-white uppercase">live</span>}
        {ponder && (
          <span className="rounded bg-amber-500/20 px-1.5 text-[11px] font-medium text-amber-800 dark:text-amber-300">
            pondering on {ponder.san}
          </span>
        )}
      </h3>
      <div className={scroll ? 'overflow-y-auto' : 'overflow-hidden'} style={{ height: `${Math.max(1, slots) * 2.75}rem` }}>
      {lines.length === 0 && <p className="text-muted-foreground">No analysis.</p>}
      {lines.map((line) => (
        <div key={line.rank} className="flex h-11 min-w-0 gap-2">
          <span
            className="mt-1.5 h-2.5 w-2.5 shrink-0 rounded-full"
            style={{ background: ARROW_COLORS[marks.get(line.rank) ?? 'bad'] }}
          />
          <div className="min-w-0 flex-1">
            <div className="flex gap-x-3 overflow-hidden whitespace-nowrap tabular-nums">
              <span className="font-semibold">{formatScore(line.score, shown!.color) || '–'}</span>
              {line.score?.wdl && <span className="text-muted-foreground">{formatWdl(line.score, shown!.color)}</span>}
              <span className="text-muted-foreground">
                d {line.depth ?? '–'}/{line.selDepth ?? '–'}
              </span>
              <span className="text-muted-foreground">n {count(line.nodes)}</span>
              <span className="text-muted-foreground">{count(line.nps)} nps</span>
            </div>
            <p className="text-muted-foreground truncate" title={numberedLine(line.san, startFen, shown!.ply)}>
              {numberedLine(line.san, startFen, shown!.ply)}
            </p>
          </div>
        </div>
      ))}
      </div>
    </section>
  );
}
