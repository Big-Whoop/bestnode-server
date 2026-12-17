import { Rich } from '@/components/Rich';
import { t } from '@/lib/i18n';
import { useState, type ReactNode } from 'react';
import { Link } from '@/components/Link';
import { PauseBadge } from '@/components/Pause';
import { EntryStandings } from '@/components/TournamentDetail';
import { Card } from '@/components/ui/card';
import { tournamentsApi, usePolled, useTournamentStream } from '@/lib/api';
import { hasTimeOdds, settingsShortForm } from '@/lib/clock';
import { largestRunning } from '@/lib/landing';
import { openingsText } from '@/lib/openings';
import { gauntletText } from '@/lib/schedule';
import { RoundSegments, roundText } from '@/components/RoundProgress';
import { playsInRounds, progressOf } from '@/lib/tournamentState';
import type { TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

export function Chip({ children }: { children: ReactNode }) {
  return <span className="bg-muted rounded-full px-2.5 py-0.5 text-xs whitespace-nowrap">{children}</span>;
}

export function chipsOf(view: TournamentView): string[] {
  const s = view.settings;
  return [
    gauntletText(view),
    settingsShortForm(s),
    t('featured.engines', { count: view.entries.filter((e) => e.status === 'active').length }),
    s.variant === 'chess960' ? t('common.chess960') : null,
    s.openings ? openingsText(s.openings) : null,
    s.rated && !hasTimeOdds(s) ? t('series.chip.rated') : null,
    s.autoJoin ? t('series.chip.autoJoin') : null,
  ].filter((chip): chip is string => chip != null);
}

/**
 * Completed green, running blue, the rest the pending track; one segment per round (Peter 2026-12-16), with available
 * opponents too, as on the game page (Peter 2026-12-17); the released round outlined when the tournament is played in
 * rounds.
 */
export function GamesBar({ view, className }: { view: TournamentView; className?: string }) {
  const progress = progressOf(view);
  if (progress.rounds.length > 1) {
    return <RoundSegments progress={progress} className={cn('h-2.5', className)} />;
  }
  const { total } = progress;
  const all = total.completed + total.failed + total.running + total.pending;
  const share = (n: number) => (all ? (100 * n) / all : 0);
  return (
    <span className={cn('bg-pending-track relative block h-2.5 overflow-hidden rounded-full', className)}>
      <span className="bg-success absolute inset-y-0 left-0" style={{ width: `${share(total.completed)}%` }} />
      {/* red, the colour of errors, for the games an engine failed in, as in the round segments */}
      <span className="bg-danger absolute inset-y-0" style={{ left: `${share(total.completed)}%`, width: `${share(total.failed)}%` }} />
      <span className="bg-running-bar absolute inset-y-0" style={{ left: `${share(total.completed + total.failed)}%`, width: `${share(total.running)}%` }} />
    </span>
  );
}

/** White's wins, the draws and Black's wins as one bar, in the players' bars' colours. */
export function ResultsBar({ view, className }: { view: TournamentView; className?: string }) {
  const summary = view.standings.summary;
  if (!summary || summary.games === 0) {
    return null;
  }
  const share = (n: number) => `${(100 * n) / summary.games}%`;
  return (
    <span className={cn('flex h-2.5 overflow-hidden rounded-full border border-border', className)}>
      <span style={{ width: share(summary.whiteWins), background: 'var(--bar-white-background)' }} />
      <span className="bg-pending dark:bg-pending-track" style={{ width: share(summary.draws) }} />
      <span style={{ width: share(summary.blackWins), background: 'var(--bar-black-background)' }} />
    </span>
  );
}

function Banner({ view }: { view: TournamentView }) {
  const { total, released } = progressOf(view);
  const done = total.completed + total.failed;
  const all = done + total.running + total.pending;
  const summary = view.standings.summary;
  return (
    <div className="grid gap-x-8 gap-y-3 px-5 pt-5 pb-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
      <div className="flex min-w-0 flex-col gap-2">
        <span className="text-muted-foreground text-xs uppercase tracking-wide">{t('featured.title')}</span>
        <div className="flex items-center gap-3">
          <Link href={`/tournaments/${encodeURIComponent(view.id)}`} className="min-w-0 truncate text-3xl font-bold hover:underline">
            {view.settings.name}
          </Link>
          {view.pause ? (
            <PauseBadge pause={view.pause} />
          ) : (
            <span className="bg-info-strong text-info-foreground rounded px-1.5 py-0.5 text-[11px] font-semibold uppercase">{t('featured.live')}</span>
          )}
        </div>
        <div className="flex flex-wrap gap-1.5">
          {chipsOf(view).map((chip) => (
            <Chip key={chip}>{chip}</Chip>
          ))}
        </div>
      </div>
      <div className="flex flex-col justify-end gap-3 text-sm">
        <div className="flex flex-col gap-1">
          <span className="flex justify-between tabular-nums">
            <span>
              <Rich k="featured.gamesDone" params={{ done, all }} tags={{ b: (text) => <b className="text-lg">{text}</b> }} />
            </span>
            <span className="flex gap-2">
              {released && playsInRounds(view) && progressOf(view).rounds.length > 1 && <span className="text-muted-foreground">{roundText(view, released.round)}</span>}
              <span className="text-info">{t('featured.running', { count: total.running })}</span>
            </span>
          </span>
          <GamesBar view={view} />
        </div>
        {summary && summary.games > 0 && (
          <div className="flex flex-col gap-1">
            <span className="flex justify-between tabular-nums">
              <span>{t('featured.white', { count: summary.whiteWins })}</span>
              <span className="text-muted-foreground">
                {t('featured.draws', { count: summary.draws, percent: Math.round((100 * summary.draws) / summary.games) })}
              </span>
              <span>{t('featured.black', { count: summary.blackWins })}</span>
            </span>
            <ResultsBar view={view} />
          </div>
        )}
      </div>
    </div>
  );
}

function Featured({ id }: { id: string }) {
  const { view, deleted } = useTournamentStream(id);
  const [failure, setFailure] = useState<string | null>(null);
  if (!view || deleted || view.status !== 'running') {
    return null;
  }
  // the standings' own actions (Withdraw, Remove), as on the tournament's page
  const act = (run: () => Promise<unknown>, confirmation?: string) => {
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    setFailure(null);
    run().catch((problem: Error) => setFailure(problem.message));
  };
  return (
    // one card: the banner, then the standings below a fine line (Peter 2026-12-16)
    <div className="flex flex-col gap-3">
      <Card>
        <Banner view={view} />
        <EntryStandings view={view} act={act} bare />
      </Card>
      {failure && <p className="rounded-md bg-danger/10 px-3 py-2 text-sm text-danger">{failure}</p>}
    </div>
  );
}

/** The largest running tournament: a banner with what matters, then its standings as on its page (Peter 2026-12-14). */
export function FeaturedTournament() {
  const { data } = usePolled(tournamentsApi.list, 30_000);
  const largest = largestRunning(data ?? []);
  return largest ? <Featured key={largest.id} id={largest.id} /> : null;
}
