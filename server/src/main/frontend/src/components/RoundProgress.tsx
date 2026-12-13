import type { GameCounts, RoundCounts } from '@/lib/tournamentState';
import { progressOf } from '@/lib/tournamentState';
import { cycleOf, roundInCycle } from '@/lib/schedule';
import type { TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/** The colours everyone knows (Peter, 2026-12-12): completed green, running blue, pending grey. */
export const STATE_TEXT = {
  completed: 'text-success',
  running: 'text-info',
  pending: 'text-pending',
} as const;

const STATE_FILL = {
  completed: 'bg-success',
  running: 'bg-info-strong',
} as const;

/** Above this many rounds the segments get too thin: one plain bar instead. */
const MOST_SEGMENTS = 40;

/** `(6 / 4 / 18)`, each number in its colour. */
export function Counts({ counts, className }: { counts: GameCounts; className?: string }) {
  return (
    <span className={cn('tabular-nums', className)}>
      (<span className={STATE_TEXT.completed}>{counts.completed}</span> / <span className={STATE_TEXT.running}>{counts.running}</span> /{' '}
      <span className={STATE_TEXT.pending}>{counts.pending}</span>)
    </span>
  );
}

function totalOf(counts: GameCounts): number {
  return counts.completed + counts.running + counts.pending;
}

/** A part of the bar: completed from the left, then running, the rest pending grey. */
function Fill({ counts, title, outlined }: { counts: GameCounts; title?: string; outlined?: boolean }) {
  const total = totalOf(counts);
  const share = (n: number) => (total === 0 ? 0 : (100 * n) / total);
  return (
    <span
      className={cn('relative min-w-0 flex-1 overflow-hidden rounded-sm bg-pending-track', outlined && 'outline-muted-foreground outline outline-1 outline-offset-1')}
      title={title}
    >
      <span className={cn('absolute inset-y-0 left-0', STATE_FILL.completed)} style={{ width: `${share(counts.completed)}%` }} />
      <span
        className={cn('absolute inset-y-0', STATE_FILL.running)}
        style={{ left: `${share(counts.completed)}%`, width: `${share(counts.running)}%` }}
      />
    </span>
  );
}

const titleOf = (round: RoundCounts) => `Round ${round.round}: ${round.completed} / ${round.running} / ${round.pending}`;

/**
 * A tournament's progress (F11): the games completed, running and pending, of the released round in round by round
 * mode and of the whole tournament otherwise; a bar with one segment per round; the legend in the same colours,
 * with the optional action beside it.
 */
export function RoundProgress({ view, action }: { view: TournamentView; action?: React.ReactNode }) {
  const progress = progressOf(view);
  if (progress.rounds.length === 0) {
    return null;
  }
  const { released } = progress;
  return (
    <div className="flex flex-col gap-1.5 text-sm" data-testid="round-progress">
      <span className="whitespace-nowrap">
        {released
          ? (view.settings.cycles ?? 1) > 1 && view.roundsPerCycle
            ? `Cycle ${cycleOf(released.round, view.roundsPerCycle)}, round ${roundInCycle(released.round, view.roundsPerCycle)}, Games: `
            : `Round ${released.round}, Games: `
          : 'Games: '}
        <Counts counts={released ?? progress.total} />
      </span>
      <div className="flex h-2 gap-0.5">
        {progress.rounds.length > MOST_SEGMENTS ? (
          <Fill counts={progress.total} />
        ) : (
          progress.rounds.map((round) => (
            <Fill key={round.round} counts={round} title={titleOf(round)} outlined={released?.round === round.round} />
          ))
        )}
      </div>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-xs whitespace-nowrap">
          (<span className={STATE_TEXT.completed}>completed</span> / <span className={STATE_TEXT.running}>running</span> /{' '}
          <span className={STATE_TEXT.pending}>pending</span>)
        </span>
        {action}
      </div>
    </div>
  );
}
