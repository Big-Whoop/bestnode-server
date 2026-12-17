import { t } from '@/lib/i18n';
import type { GameCounts, Progress, RoundCounts } from '@/lib/tournamentState';
import { progressOf } from '@/lib/tournamentState';
import { cycleOf, roundInCycle } from '@/lib/schedule';
import type { TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

/**
 * The colours everyone knows (Peter, 2026-12-12): completed green, running blue, pending grey; and red, the colour
 * of errors, for the games an engine failed in (Peter, 2026-12-14).
 */
export const STATE_TEXT = {
  completed: 'text-success',
  failed: 'text-danger',
  running: 'text-info',
  pending: 'text-pending',
} as const;

const STATE_FILL = {
  completed: 'bg-success',
  failed: 'bg-danger',
  running: 'bg-running-bar',
} as const;

/** Above this many rounds the segments get too thin: one plain bar instead. */
const MOST_SEGMENTS = 40;

/**
 * `(6 / 4 / 18)`, each number in its colour; `(5 / 1 / 4 / 18)` with the failed games in red when there are any.
 * `failures` shows the failed games' number even when it is 0, to line up with counts that have one.
 */
export function Counts({ counts, failures = counts.failed > 0, className }: { counts: GameCounts; failures?: boolean; className?: string }) {
  return (
    <span className={cn('tabular-nums', className)} data-testid="counts">
      (<span className={STATE_TEXT.completed}>{counts.completed}</span> /{' '}
      {failures && (
        <>
          {/* red only for an actual failure: a 0 is no error */}
          <span className={counts.failed > 0 ? STATE_TEXT.failed : 'text-muted-foreground'}>{counts.failed}</span> /{' '}
        </>
      )}
      <span className={STATE_TEXT.running}>{counts.running}</span> / <span className={STATE_TEXT.pending}>{counts.pending}</span>)
    </span>
  );
}

function totalOf(counts: GameCounts): number {
  return counts.completed + counts.failed + counts.running + counts.pending;
}

/** A part of the bar: completed from the left, then failed, then running, the rest pending grey. */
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
        className={cn('absolute inset-y-0', STATE_FILL.failed)}
        style={{ left: `${share(counts.completed)}%`, width: `${share(counts.failed)}%` }}
      />
      <span
        className={cn('absolute inset-y-0', STATE_FILL.running)}
        style={{ left: `${share(counts.completed + counts.failed)}%`, width: `${share(counts.running)}%` }}
      />
    </span>
  );
}

const titleOf = (round: RoundCounts) =>
  t(round.failed > 0 ? 'round.titleFailed' : 'round.title', {
    round: round.round,
    completed: round.completed,
    failed: round.failed,
    running: round.running,
    pending: round.pending,
  });

/** `Round 5`, `Round 5 of 7` in a Swiss, `Cycle 2, round 3` with cycles. */
export function roundText(view: Pick<TournamentView, 'settings' | 'roundsPerCycle'>, round: number): string {
  if ((view.settings.cycles ?? 1) > 1 && view.roundsPerCycle) {
    return t('round.cycle', { cycle: cycleOf(round, view.roundsPerCycle), round: roundInCycle(round, view.roundsPerCycle) });
  }
  return view.settings.format === 'swiss' && view.roundsPerCycle ? t('round.of', { round, rounds: view.roundsPerCycle }) : t('round.plain', { round });
}

/** The bar with one segment per round, the released round outlined; one plain bar when the rounds are too many. */
export function RoundSegments({ progress, className }: { progress: Progress; className?: string }) {
  return (
    <span className={cn('flex gap-0.5', className)} data-round-segments>
      {progress.rounds.length > MOST_SEGMENTS ? (
        <Fill counts={progress.total} />
      ) : (
        progress.rounds.map((round) => (
          <Fill key={round.round} counts={round} title={titleOf(round)} outlined={progress.released?.round === round.round} />
        ))
      )}
    </span>
  );
}

/**
 * A tournament's progress (F11): the games completed, failed, running and pending, of the released round in round
 * by round mode and of the whole tournament otherwise; a bar with one segment per round; the legend in the same
 * colours, with the optional action beside it.
 */
export function RoundProgress({ view, action }: { view: TournamentView; action?: React.ReactNode }) {
  const progress = progressOf(view);
  if (progress.rounds.length === 0) {
    return null;
  }
  const { released } = progress;
  // once an engine failed, every count of the tournament shows the failed games, so the legend fits them all
  const failures = progress.total.failed > 0;
  return (
    <div className="flex flex-col gap-1.5 text-sm" data-testid="round-progress">
      <span className="whitespace-nowrap">
        {released ? `${roundText(view, released.round)}, Games: ` : 'Games: '}
        <Counts counts={released ?? progress.total} failures={failures} />
      </span>
      <RoundSegments progress={progress} className="h-2" />
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="text-xs whitespace-nowrap">
          (<span className={STATE_TEXT.completed}>{t('round.legend.completed')}</span> /{' '}
          {failures && (
            <>
              <span className={STATE_TEXT.failed}>{t('round.legend.failed')}</span> /{' '}
            </>
          )}
          <span className={STATE_TEXT.running}>{t('round.legend.running')}</span> / <span className={STATE_TEXT.pending}>{t('round.legend.pending')}</span>)
        </span>
        {action}
      </div>
    </div>
  );
}
