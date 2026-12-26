import { t } from '@/lib/i18n';
import type { ReactNode } from 'react';
import { Link } from '@/components/Link';
import { durationShort } from '@/lib/duration';
import { noteInWords } from '@/lib/rotation';
import { browserZone, localClock, stateClass, stateWord } from '@/lib/series';
import type { SeriesOccurrence, SeriesView } from '@/lib/types';
import { when } from '@/lib/update';
import { cn } from '@/lib/utils';

/** A series' or rotation's state: active, paused or ended. */
export function StateBadge({ state }: { state: SeriesView['state'] }) {
  return (
    <span className={cn('inline-flex h-6 shrink-0 items-center rounded-md bg-muted px-2 text-xs font-semibold', stateClass(state))} data-series-state>
      {stateWord(state)}
    </span>
  );
}

/** A moment in the viewer's zone, and in the series' zone when that is another one. */
export function Moment({ iso, zone }: { iso: string; zone: string }) {
  const other = zone !== browserZone();
  return (
    <span>
      {when(iso)}
      {other && <span className="text-muted-foreground"> ({localClock(iso, zone)} {zone})</span>}
    </span>
  );
}

/** A small label on a tournament of a series. */
export function OccurrenceBadge({ kind, children }: { kind: 'live' | 'open' | 'finished' | 'muted' | 'error'; children: ReactNode }) {
  const tone = {
    live: 'bg-info-strong text-info-foreground',
    open: 'bg-card text-foreground border border-border',
    finished: 'bg-success/15 text-success',
    muted: 'bg-muted text-muted-foreground',
    error: 'bg-danger/15 text-danger',
  }[kind];
  return <span className={cn('inline-flex shrink-0 items-center justify-self-start rounded px-1.5 py-0.5 text-[11px] font-semibold uppercase', tone)}>{children}</span>;
}

/** An occurrence's badge: live blue, finished green, missed red (the server was down), the rest grey. */
function occurrenceBadge(occurrence: SeriesOccurrence): [string, 'live' | 'open' | 'finished' | 'muted' | 'error'] {
  if (occurrence.state === 'missed') {
    return [t('seriesPage.badge.missed'), 'error'];
  }
  if (occurrence.state === 'skipped') {
    return [t('seriesPage.badge.skipped'), 'muted'];
  }
  switch (occurrence.status) {
    case 'running':
      return [t('seriesPage.badge.live'), 'live'];
    case 'registering':
      return [t('seriesPage.badge.open'), 'open'];
    case 'finished':
      return [t('seriesPage.badge.finished'), 'finished'];
    case 'cancelled':
      return [t('seriesPage.badge.cancelled'), 'muted'];
    default:
      return [t('seriesPage.badge.deleted'), 'muted'];
  }
}

/** One of the past, running or open tournaments of a series or a rotation, with its state and winner. */
export function OccurrenceRow({ occurrence, zone, now }: { occurrence: SeriesOccurrence; zone: string; now: number }) {
  const [word, kind] = occurrenceBadge(occurrence);
  const duration = occurrence.state === 'opened' ? durationShort(occurrence, now) : null;
  const details = [occurrence.state === 'opened' ? t('seriesPage.entries', { count: occurrence.entries }) : null, duration].filter(Boolean).join(' · ');
  const body = (
    <>
      <OccurrenceBadge kind={kind}>{word}</OccurrenceBadge>
      <span className="min-w-0">
        <span className="block truncate font-semibold">{occurrence.name ?? <Moment iso={occurrence.due} zone={zone} />}</span>
        {occurrence.note ? (
          <span className={cn('block text-xs', occurrence.state === 'missed' ? 'text-danger' : 'text-muted-foreground')}>{noteInWords(occurrence.note)}</span>
        ) : (
          details && <span className={cn('block text-xs', occurrence.status === 'running' ? 'text-info' : 'text-muted-foreground')}>{details}</span>
        )}
      </span>
      {occurrence.winner ? (
        <span className="min-w-0 text-right">
          <span className="text-muted-foreground block text-xs">{t('seriesPage.winner')}</span>
          <b className="block truncate">{occurrence.winner}</b>
        </span>
      ) : (
        <span />
      )}
    </>
  );
  const row = 'grid grid-cols-[5.5rem_minmax(0,1fr)_minmax(0,auto)] items-center gap-4 px-4 py-2.5 text-sm';
  return occurrence.tournamentId ? (
    <Link href={`/tournaments/${encodeURIComponent(occurrence.tournamentId)}`} className={cn(row, 'hover:bg-muted')} data-occurrence>
      {body}
    </Link>
  ) : (
    <div className={cn(row, 'text-muted-foreground')} data-occurrence>
      {body}
    </div>
  );
}
