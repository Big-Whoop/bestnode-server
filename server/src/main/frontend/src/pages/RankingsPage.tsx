import { locale, t } from '@/lib/i18n';
import { useState, type ReactNode } from 'react';
import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { PlaceNumber } from '@/components/TournamentStory';
import { Card, CardHeader } from '@/components/ui/card';
import { rankingsApi, usePolled } from '@/lib/api';
import { formatElo, formatError } from '@/lib/elo';
import {
  axisOf,
  climberOf,
  dayText,
  emptyPeriodText,
  featuresText,
  LISTED_GAMES,
  periodKinds,
  periodLabel,
  periodText,
  weekChanges,
  winsBySetup,
  winsTitle,
  type WeekChange,
} from '@/lib/rankings';
import { rankingsPath, setupPath } from '@/lib/router';
import type { PeriodKind, PeriodSummary, PeriodView, RankingView, SetupRow, UserRow, Variant, WinView } from '@/lib/types';
import { ownerLine } from '@/lib/names';
import { cn } from '@/lib/utils';

const variants = (): [Variant, string][] => [
  ['standard', t('common.standard')],
  ['chess960', t('common.chess960')],
];

/** Two or more links of which one is shown as chosen. */
function Choice<T extends string>({ options, chosen, href, label }: { options: [T, string][]; chosen: T; href: (value: T) => string; label: string }) {
  return (
    <nav className="flex rounded-md border border-border text-sm" aria-label={label}>
      {options.map(([value, text]) => (
        <Link
          key={value}
          href={href(value)}
          aria-current={value === chosen ? 'page' : undefined}
          className={cn('px-3 py-1 first:rounded-l-md last:rounded-r-md', value === chosen ? 'bg-primary text-primary-foreground' : 'hover:bg-muted')}
        >
          {text}
        </Link>
      ))}
    </nav>
  );
}

/** What the ranking counts, all rated games (F46) or a period's (F51), and when it was computed or frozen. */
export function computedText(ranking: Pick<RankingView, 'computedAt' | 'period'>): string {
  if (!ranking.computedAt) {
    return t('rankings.notComputed');
  }
  const computed = new Date(ranking.computedAt).toLocaleString(locale(), { dateStyle: 'medium', timeStyle: 'short' });
  if (ranking.period) {
    return ranking.period.final ? t('rankings.frozen', { when: computed }) : t('rankings.computedPeriod', { when: computed });
  }
  return t('rankings.computed', { when: computed });
}

/** A rating as `+142 ±18`, the interval muted; provisional ones end in `?`. */
function Rating({ elo, error, provisional, big }: { elo: number; error: number | null; provisional?: boolean; big?: boolean }) {
  return (
    <span className="tabular-nums whitespace-nowrap">
      <span className={cn('font-semibold', big && 'text-2xl font-bold')}>{formatElo(elo)}</span>
      {error != null && <span className="text-muted-foreground text-xs"> {formatError(error)}</span>}
      {provisional && <span className="text-muted-foreground"> ?</span>}
    </span>
  );
}

/** A small cup with the number of periods a setup won (F51); the names of the periods on hover. */
export function Wins({ wins }: { wins: WinView[] | undefined }) {
  if (!wins?.length) {
    return null;
  }
  return (
    <span className="text-warning inline-flex shrink-0 items-center gap-0.5 text-xs font-semibold tabular-nums" title={winsTitle(wins)} data-wins>
      <svg viewBox="0 0 16 16" className="h-3.5 w-3.5" fill="currentColor" aria-hidden>
        <path d="M4 1h8v1.5h2.5V5a3 3 0 0 1-3 3h-.2A4 4 0 0 1 8.8 10v2H11v2H5v-2h2.2v-2A4 4 0 0 1 4.7 8h-.2a3 3 0 0 1-3-3V2.5H4V1Zm0 3H3v1a1.5 1.5 0 0 0 1 1.4V4Zm8 0v2.4A1.5 1.5 0 0 0 13 5V4h-1Z" />
      </svg>
      {wins.length > 1 && wins.length}
      <span className="sr-only">{winsTitle(wins)}</span>
    </span>
  );
}

/** Where a value sits on the chart's axis, in per cent from the left. */
const at = (value: number, axis: number) => `${50 + (50 * Math.max(-axis, Math.min(axis, value))) / axis}%`;
const ticksOf = (axis: number) => [-axis, -axis / 2, 0, axis / 2, axis];

/** The rating as a dot on the shared axis with its 95 % interval as a bar; the grid at every half of the axis. */
function Interval({ elo, error, provisional, axis }: { elo: number; error: number | null; provisional: boolean; axis: number }) {
  const width = Math.min(error ?? 0, 2 * axis);
  return (
    <span className="relative block h-4" aria-hidden>
      {ticksOf(axis).map((tick) => (
        <span key={tick} className={cn('absolute inset-y-0 w-px', tick === 0 ? 'bg-border' : 'bg-muted')} style={{ left: at(tick, axis) }} />
      ))}
      <span
        className={cn('absolute top-1/2 h-1.5 -translate-y-1/2 rounded-full', provisional ? 'bg-pending-track' : 'bg-info/40')}
        style={{ left: at(elo - width, axis), right: `calc(100% - ${at(elo + width, axis)})` }}
      />
      <span
        className={cn('border-card absolute top-1/2 h-3 w-3 -translate-x-1/2 -translate-y-1/2 rounded-full border-2', provisional ? 'bg-pending' : 'bg-info')}
        style={{ left: at(elo, axis) }}
      />
    </span>
  );
}

/** The axis' labels above the chart's column. */
function Axis({ axis }: { axis: number }) {
  return (
    <span className="relative block h-3">
      {ticksOf(axis).map((tick) => (
        <span key={tick} className="absolute -translate-x-1/2 text-[10px] tabular-nums" style={{ left: at(tick, axis) }}>
          {formatElo(tick)}
        </span>
      ))}
    </span>
  );
}

/** Places gained in the week (▲, green) or lost (▼, muted); a dash for none, nothing for a setup not listed then. */
function Week({ change }: { change: WeekChange | undefined }) {
  if (!change) {
    return <span />;
  }
  const { places, elo } = change;
  const title =
    places === 0
      ? t('rankings.weekSame', { elo: formatElo(elo) })
      : places > 0
        ? t('rankings.weekUp', { count: places, elo: formatElo(elo) })
        : t('rankings.weekDown', { count: -places, elo: formatElo(elo) });
  return (
    <span className={cn('text-center text-xs font-semibold tabular-nums', places > 0 ? 'text-success' : 'text-muted-foreground')} title={title} data-week>
      {places === 0 ? '–' : places > 0 ? `▲${places}` : `▼${-places}`}
    </span>
  );
}

const SETUP_GRID = 'grid-cols-[2rem_1.5rem_minmax(0,1fr)_6.5rem] md:grid-cols-[2rem_1.5rem_minmax(0,1fr)_minmax(0,0.6fr)_6.5rem] lg:grid-cols-[2rem_1.5rem_minmax(0,1fr)_minmax(0,0.6fr)_minmax(10rem,1.6fr)_6.5rem_3.5rem_5.5rem]';

function SetupsList({ variant, ranking }: { variant: Variant; ranking: RankingView }) {
  const rows = ranking.setups;
  const axis = axisOf(rows);
  // ▲▼ only for all time (F51)
  const changes = ranking.period ? new Map<number, WeekChange>() : weekChanges(ranking);
  const wins = winsBySetup(ranking.wins);
  return (
    <div className="divide-y divide-border text-sm" data-setups>
      <div className={cn('text-muted-foreground grid items-end gap-3 px-4 py-1 text-xs', SETUP_GRID)}>
        <span className="text-right">#</span>
        <span title={ranking.period ? undefined : t('rankings.weekTitle')} className="text-center">
          {ranking.period ? '' : '±'}
        </span>
        <span>{t('rankings.setup')}</span>
        <span className="hidden md:block">{t('rankings.ownerMachine')}</span>
        <span className="hidden lg:block">
          <Axis axis={axis} />
        </span>
        <span className="text-right" title={t('rankings.eloTitle')}>
          {t('rankings.elo')}
        </span>
        <span className="hidden text-right lg:block">{t('rankings.games')}</span>
        <span className="hidden text-right lg:block">{t('rankings.lastPlayed')}</span>
      </div>
      {rows.map((row, index) => {
        const firstApart = !row.connected && (index === 0 || rows[index - 1].connected);
        return (
          <div
            key={row.id}
            data-provisional={row.provisional || undefined}
            className={cn('grid items-center gap-3 px-4 py-2', SETUP_GRID, row.provisional && 'text-muted-foreground', firstApart && 'border-t-2')}
          >
            <span className="text-right">{row.place != null && !row.provisional ? <PlaceNumber place={row.place} /> : row.place != null ? row.place : ''}</span>
            <Week change={changes.get(row.id)} />
            <span className="min-w-0">
              <span className="flex min-w-0 items-center gap-1.5">
                <Link href={setupPath(variant, row.id)} className={cn('block truncate hover:underline', !row.provisional && 'font-semibold')}>
                  {row.displayName ?? row.version ?? row.engine}
                </Link>
                <Wins wins={wins.get(row.id)} />
              </span>
              <span className="text-muted-foreground block truncate text-xs" title={featuresText(row, false) || undefined} data-features>
                {featuresText(row) || ownerLine(row.client)}
              </span>
            </span>
            <span className="text-muted-foreground hidden min-w-0 truncate text-xs md:block" title={row.machine ?? undefined}>
              {[ownerLine(row.client), row.machine].filter(Boolean).join(' · ')}
            </span>
            <span className="hidden lg:block">
              {row.elo != null && <Interval elo={row.elo} error={row.eloError} provisional={row.provisional} axis={axis} />}
            </span>
            <span className="text-right">
              {row.connected && row.elo != null ? (
                <Rating elo={row.elo} error={row.eloError} provisional={row.provisional} />
              ) : (
                <span className="text-xs italic">{t('rankings.notConnected')}</span>
              )}
            </span>
            <span className="text-muted-foreground hidden text-right text-xs tabular-nums lg:block">{row.games}</span>
            <span className="text-muted-foreground hidden text-right text-xs whitespace-nowrap lg:block">{dayText(row.lastPlayed)}</span>
          </div>
        );
      })}
    </div>
  );
}

const USER_GRID = 'grid-cols-[2rem_minmax(0,0.6fr)_minmax(0,1fr)_6.5rem] lg:grid-cols-[2rem_minmax(0,0.6fr)_minmax(0,1fr)_minmax(10rem,1.6fr)_6.5rem]';

function UsersList({ variant, rows, wins }: { variant: Variant; rows: UserRow[]; wins: Map<number, WinView[]> }) {
  const axis = axisOf(rows);
  return (
    <div className="divide-y divide-border text-sm" data-users>
      <div className={cn('text-muted-foreground grid items-end gap-3 px-4 py-1 text-xs', USER_GRID)}>
        <span className="text-right">#</span>
        <span>{t('rankings.user')}</span>
        <span>{t('rankings.bestSetup')}</span>
        <span className="hidden lg:block">
          <Axis axis={axis} />
        </span>
        <span className="text-right">{t('rankings.elo')}</span>
      </div>
      {rows.map((row) => (
        <div key={row.user} data-provisional={row.provisional || undefined} className={cn('grid items-center gap-3 px-4 py-2', USER_GRID, row.provisional && 'text-muted-foreground')}>
          <span className="text-right">{row.provisional ? row.place : <PlaceNumber place={row.place} />}</span>
          <span className={cn('truncate', !row.provisional && 'font-semibold')}>{row.user}</span>
          <span className="flex min-w-0 items-center gap-1.5">
            <Link href={setupPath(variant, row.setup)} className="min-w-0 truncate hover:underline">
              {row.displayName ?? t('setup.setup', { id: row.setup })}
            </Link>
            <Wins wins={wins.get(row.setup)} />
          </span>
          <span className="hidden lg:block">{row.elo != null && <Interval elo={row.elo} error={row.eloError} provisional={row.provisional} axis={axis} />}</span>
          <span className="text-right">{row.elo != null ? <Rating elo={row.elo} error={row.eloError} provisional={row.provisional} /> : '—'}</span>
        </div>
      ))}
    </div>
  );
}

/** A tile of the top row: a label above, the setup, its owner and machine. */
function Highlight({ label, mark, row, value, sub }: { label: string; mark: ReactNode; row: SetupRow; value: ReactNode; sub: string }) {
  return (
    <Card className="flex items-center gap-4 px-5 py-4">
      {mark}
      <div className="min-w-0">
        <div className="text-muted-foreground text-[11px] tracking-wide uppercase">{label}</div>
        <div className="truncate font-semibold">{row.displayName ?? row.version ?? row.engine}</div>
        <div className="text-muted-foreground truncate text-xs">{sub}</div>
      </div>
      <span className="ml-auto shrink-0">{value}</span>
    </Card>
  );
}

/** The heading of a period's ranking (F51): arrows to the period before and after, its label, running or final. */
function PeriodHeading({ variant, tab, period }: { variant: Variant; tab: 'setups' | 'users'; period: PeriodView }) {
  const arrow = (key: string | null, text: string, label: string) =>
    key ? (
      <Link href={rankingsPath(variant, tab, period.kind, key)} className="rounded px-1.5 hover:bg-muted" aria-label={label} title={label}>
        {text}
      </Link>
    ) : (
      <span className="text-muted-foreground/40 px-1.5" aria-hidden>
        {text}
      </span>
    );
  return (
    <span className="flex items-center gap-1 text-sm" data-period>
      {arrow(period.previous, '‹', t(`rankings.previous.${period.kind}`))}
      <span className="font-semibold">{periodText(period)}</span>
      {arrow(period.next, '›', t(`rankings.next.${period.kind}`))}
    </span>
  );
}

/** A user's tile of the top row: a finished period's winning user (F51). */
function UserHighlight({ label, row }: { label: string; row: UserRow }) {
  return (
    <Card className="flex items-center gap-4 px-5 py-4">
      <PlaceNumber place={1} big />
      <div className="min-w-0">
        <div className="text-muted-foreground text-[11px] tracking-wide uppercase">{label}</div>
        <div className="truncate font-semibold">{row.user}</div>
        <div className="text-muted-foreground truncate text-xs">{row.displayName ?? t('setup.setup', { id: row.setup })}</div>
      </div>
      <span className="ml-auto shrink-0">{row.elo != null && <Rating elo={row.elo} error={row.eloError} big />}</span>
    </Card>
  );
}

const HALL_GRID = 'grid-cols-[minmax(0,0.8fr)_minmax(0,1.4fr)_6.5rem] md:grid-cols-[minmax(0,0.8fr)_minmax(0,1.4fr)_minmax(0,0.8fr)_6.5rem_3.5rem]';

/** The hall of fame of a kind of period (F51): the winners of its finished periods, newest first, in pages. */
function HallOfFame({ variant, kind, tab }: { variant: Variant; kind: PeriodKind; tab: 'setups' | 'users' }) {
  const [page, setPage] = useState(0);
  const { data } = usePolled(() => rankingsApi.periods(variant, kind, page), 60_000, [variant, kind, page]);
  if (!data || data.total === 0) {
    return null;
  }
  const pages = Math.ceil(data.total / data.pageSize);
  return (
    <Card data-hall-of-fame>
      <CardHeader className="flex flex-row items-center justify-between px-4">
        <h2 className="font-semibold">{t('rankings.hallOfFame')}</h2>
        {pages > 1 && (
          <span className="flex items-center gap-2 text-xs">
            <button type="button" className="rounded px-1.5 hover:bg-muted disabled:opacity-40" disabled={page === 0} onClick={() => setPage(page - 1)}>
              {t('rankings.newer')}
            </button>
            <span className="text-muted-foreground">
              {page + 1} / {pages}
            </span>
            <button type="button" className="rounded px-1.5 hover:bg-muted disabled:opacity-40" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>
              {t('rankings.older')}
            </button>
          </span>
        )}
      </CardHeader>
      <div className="divide-y divide-border text-sm">
        <div className={cn('text-muted-foreground grid gap-3 px-4 py-1 text-xs', HALL_GRID)}>
          <span>{t('rankings.period')}</span>
          <span>{t('rankings.winner')}</span>
          <span className="hidden md:block">{t('rankings.bestUser')}</span>
          <span className="text-right">{t('rankings.elo')}</span>
          <span className="hidden text-right md:block">{t('rankings.games')}</span>
        </div>
        {data.periods.map((summary: PeriodSummary) => {
          const winner = summary.podium[0];
          return (
            <div key={summary.period.key} className={cn('grid items-center gap-3 px-4 py-2', HALL_GRID)}>
              <Link href={rankingsPath(variant, tab, kind, summary.period.key)} className="truncate hover:underline">
                {periodLabel(summary.period)}
              </Link>
              <span className="min-w-0">
                {winner ? (
                  <>
                    <Link href={setupPath(variant, winner.id)} className="block truncate font-semibold hover:underline">
                      {winner.displayName ?? winner.version ?? winner.engine}
                    </Link>
                    <span className="text-muted-foreground block truncate text-xs">{[ownerLine(winner.client), featuresText(winner)].filter(Boolean).join(' · ')}</span>
                  </>
                ) : (
                  <span className="text-muted-foreground text-xs italic">{t('rankings.noListedSetup', { count: LISTED_GAMES })}</span>
                )}
              </span>
              <span className="hidden truncate md:block">{summary.winner?.user ?? ''}</span>
              <span className="text-right">{winner?.elo != null ? <Rating elo={winner.elo} error={winner.eloError} /> : ''}</span>
              <span className="text-muted-foreground hidden text-right text-xs tabular-nums md:block">{winner?.games ?? ''}</span>
            </div>
          );
        })}
      </div>
    </Card>
  );
}

/** The winner of the period before, shown while the current one has no listed setup yet (F51). */
function PreviousWinner({ variant, kind }: { variant: Variant; kind: PeriodKind }) {
  const { data } = usePolled(() => rankingsApi.periods(variant, kind, 0), null, [variant, kind]);
  const last = data?.periods[0];
  const winner = last?.podium[0];
  if (!last || !winner) {
    return null;
  }
  return (
    <span className="text-muted-foreground block text-xs">
      {t('rankings.winnerOf', { period: periodLabel(last.period) })}{' '}
      <Link href={setupPath(variant, winner.id)} className="text-foreground font-semibold hover:underline">
        {winner.displayName ?? winner.version ?? winner.engine}
      </Link>{' '}
      ({ownerLine(winner.client)})
    </span>
  );
}

/**
 * The rankings of setups and users across rated tournaments (F18), one per variant: each rating as a dot with its
 * 95 % interval on one axis, the best setup and the week's climber above (Peter 2026-12-15, proposal B); setups listed
 * from 20 games over all rated games (F46), provisional ones muted with `?`, those whose games do not reach the largest
 * group below without a rating. Each setup shows what makes it: version, threads, hash and processor. Besides all time,
 * the current or an earlier month, season or year, each its own fit over the games that ended in it, finished ones
 * frozen with their winners and a hall of fame (F51).
 */
export function RankingsPage({ variant, tab, period, periodKey }: { variant: Variant; tab: 'setups' | 'users'; period?: PeriodKind; periodKey?: string }) {
  const { data: ranking, error } = usePolled(() => rankingsApi.ranking(variant, period, periodKey), 60_000, [variant, period, periodKey]);
  const rows = tab === 'users' ? (ranking?.users.length ?? 0) : (ranking?.setups.length ?? 0);
  const best = ranking?.setups.find((row) => row.place === 1 && row.elo != null && !row.provisional);
  const bestUser = ranking?.users.find((row) => row.place === 1 && !row.provisional);
  const shown = ranking?.period ?? null;
  const climber = ranking && !shown ? climberOf(ranking) : null;
  const owner = (row: SetupRow) => [ownerLine(row.client), featuresText(row)].filter(Boolean).join(' · ');
  const secondTile = shown?.final && bestUser ? 'user' : climber ? 'climber' : null;
  const bestLabel = !shown ? t('rankings.bestSetup') : t(shown.final ? 'rankings.winnerIn' : 'rankings.leadingIn', { period: periodLabel(shown) });
  const wins = winsBySetup(ranking?.wins);
  return (
    <div className="flex flex-col gap-4">
      {/* no title: the menu says which page this is */}
      <div className="grid gap-4 lg:grid-cols-4">
        <Card className={cn('flex flex-col justify-between gap-3 px-5 py-4', best && secondTile ? 'lg:col-span-2' : best || secondTile ? 'lg:col-span-3' : 'lg:col-span-4')}>
          <p className="text-muted-foreground text-sm">
            {t('rankings.intro')}
          </p>
          <div className="flex flex-wrap items-center gap-3">
            <Choice label={t('rankings.variant')} options={variants()} chosen={variant} href={(value) => rankingsPath(value, tab, period)} />
            <Choice
              label={t('rankings.period')}
              options={[['all', t('rankings.allTime')], ...periodKinds()]}
              chosen={period ?? 'all'}
              href={(value) => (value === 'all' ? rankingsPath(variant, tab) : rankingsPath(variant, tab, value))}
            />
            <Choice
              label={t('rankings.ranking')}
              options={[
                ['setups', t('rankings.setups')],
                ['users', t('rankings.users')],
              ]}
              chosen={tab}
              href={(value) => rankingsPath(variant, value, period, periodKey)}
            />
          </div>
        </Card>
        {best && (
          <Highlight
            label={bestLabel}
            mark={<PlaceNumber place={1} big />}
            row={best}
            value={<Rating elo={best.elo!} error={best.eloError} big />}
            sub={shown ? t('rankings.ownerGames', { owner: owner(best), count: best.games }) : owner(best)}
          />
        )}
        {secondTile === 'user' && bestUser && shown && <UserHighlight label={t('rankings.bestUserIn', { period: periodLabel(shown) })} row={bestUser} />}
        {secondTile === 'climber' && climber && (
          <Highlight
            label={t('rankings.climber')}
            mark={<span className="text-success text-3xl font-bold">▲</span>}
            row={climber.row}
            value={<span className="text-success text-2xl font-bold tabular-nums">{formatElo(climber.change.elo)}</span>}
            sub={owner(climber.row)}
          />
        )}
      </div>
      <Problem text={error} />
      {ranking && (
        <Card>
          <CardHeader className="px-4">
            {shown ? (
              <span className="flex flex-wrap items-center justify-between gap-2">
                <PeriodHeading variant={variant} tab={tab} period={shown} />
                <span className="text-muted-foreground text-xs">{computedText(ranking)}</span>
              </span>
            ) : (
              <span className="text-muted-foreground text-xs">{computedText(ranking)}</span>
            )}
          </CardHeader>
          {shown && !shown.final && !best && (
            <div className="border-b border-border px-4 py-2 text-sm" data-empty-period>
              <span className="block">{emptyPeriodText(shown.kind)}</span>
              <PreviousWinner variant={variant} kind={shown.kind} />
            </div>
          )}
          {rows === 0 ? (
            <p className="text-muted-foreground px-4 py-4 text-sm">{shown ? t('rankings.nonePeriod', { period: periodLabel(shown) }) : t('rankings.none')}</p>
          ) : tab === 'users' ? (
            <UsersList variant={variant} rows={ranking.users} wins={wins} />
          ) : (
            <SetupsList variant={variant} ranking={ranking} />
          )}
          <p className="text-muted-foreground border-t border-border px-4 py-2 text-xs">
            {t('rankings.explainSetup')}{' '}
            {shown ? t(`rankings.explainPeriod.${shown.kind}`, { period: periodLabel(shown) }) : t('rankings.explainAllTime')}{' '}
            {t('rankings.explainProvisional', { count: LISTED_GAMES })}
            {shown ? '' : ` ${t('rankings.explainWeek')}`} {t('rankings.explainCup')}
            {tab === 'users' && ` ${t('rankings.explainUsers')}`}
          </p>
        </Card>
      )}
      {period && <HallOfFame variant={variant} kind={period} tab={tab} />}
    </div>
  );
}
