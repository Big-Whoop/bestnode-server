import type { ReactNode } from 'react';
import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { PlaceNumber } from '@/components/TournamentStory';
import { Card, CardHeader } from '@/components/ui/card';
import { rankingsApi, usePolled } from '@/lib/api';
import { formatElo, formatError } from '@/lib/elo';
import { axisOf, climberOf, dayText, featuresText, LISTED_GAMES, weekChanges, type WeekChange } from '@/lib/rankings';
import { rankingsPath, setupPath } from '@/lib/router';
import type { RankingView, SetupRow, UserRow, Variant } from '@/lib/types';
import { ownerLine } from '@/lib/names';
import { cn } from '@/lib/utils';

const VARIANTS: [Variant, string][] = [
  ['standard', 'Standard'],
  ['chess960', 'Chess960'],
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

/** What the ranking counts, all rated games (F46), and when it was computed. */
export function computedText(ranking: Pick<RankingView, 'computedAt'>): string {
  if (!ranking.computedAt) {
    return 'Not computed yet';
  }
  const computed = new Date(ranking.computedAt).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });
  return `All rated games · computed ${computed}`;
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
  const title = `${places === 0 ? 'Same place' : places > 0 ? `${places} place${places === 1 ? '' : 's'} up` : `${-places} place${places === -1 ? '' : 's'} down`} and ${formatElo(elo)} Elo in 7 days`;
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
  const changes = weekChanges(ranking);
  return (
    <div className="divide-y divide-border text-sm" data-setups>
      <div className={cn('text-muted-foreground grid items-end gap-3 px-4 py-1 text-xs', SETUP_GRID)}>
        <span className="text-right">#</span>
        <span title="Places gained or lost in 7 days" className="text-center">
          ±
        </span>
        <span>Setup</span>
        <span className="hidden md:block">Owner and machine</span>
        <span className="hidden lg:block">
          <Axis axis={axis} />
        </span>
        <span className="text-right" title="Elo relative to the listed setups' mean, with its 95 % interval">
          Elo
        </span>
        <span className="hidden text-right lg:block">Games</span>
        <span className="hidden text-right lg:block">Last played</span>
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
              <Link href={setupPath(variant, row.id)} className={cn('block truncate hover:underline', !row.provisional && 'font-semibold')}>
                {row.displayName ?? row.version ?? row.engine}
              </Link>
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
                <span className="text-xs italic">not connected yet</span>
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

function UsersList({ variant, rows }: { variant: Variant; rows: UserRow[] }) {
  const axis = axisOf(rows);
  return (
    <div className="divide-y divide-border text-sm" data-users>
      <div className={cn('text-muted-foreground grid items-end gap-3 px-4 py-1 text-xs', USER_GRID)}>
        <span className="text-right">#</span>
        <span>User</span>
        <span>Best setup</span>
        <span className="hidden lg:block">
          <Axis axis={axis} />
        </span>
        <span className="text-right">Elo</span>
      </div>
      {rows.map((row) => (
        <div key={row.user} data-provisional={row.provisional || undefined} className={cn('grid items-center gap-3 px-4 py-2', USER_GRID, row.provisional && 'text-muted-foreground')}>
          <span className="text-right">{row.provisional ? row.place : <PlaceNumber place={row.place} />}</span>
          <span className={cn('truncate', !row.provisional && 'font-semibold')}>{row.user}</span>
          <Link href={setupPath(variant, row.setup)} className="min-w-0 truncate hover:underline">
            {row.displayName ?? `Setup ${row.setup}`}
          </Link>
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

/**
 * The rankings of setups and users across rated tournaments (F18), one per variant: each rating as a dot with its
 * 95 % interval on one axis, the best setup and the week's climber above (Peter 2026-12-15, proposal B); setups listed
 * from 20 games over all rated games (F46), provisional ones muted with `?`, those whose games do not reach the largest
 * group below without a rating. Each setup shows what makes it: version, threads, hash and processor.
 */
export function RankingsPage({ variant, tab }: { variant: Variant; tab: 'setups' | 'users' }) {
  const { data: ranking, error } = usePolled(() => rankingsApi.ranking(variant), 60_000, [variant]);
  const rows = tab === 'users' ? (ranking?.users.length ?? 0) : (ranking?.setups.length ?? 0);
  const best = ranking?.setups.find((row) => row.place === 1 && row.elo != null && !row.provisional);
  const climber = ranking ? climberOf(ranking) : null;
  const owner = (row: SetupRow) => [ownerLine(row.client), featuresText(row)].filter(Boolean).join(' · ');
  return (
    <div className="flex flex-col gap-4">
      {/* no title: the menu says which page this is */}
      <div className="grid gap-4 lg:grid-cols-4">
        <Card className={cn('flex flex-col justify-between gap-3 px-5 py-4', best && climber ? 'lg:col-span-2' : best || climber ? 'lg:col-span-3' : 'lg:col-span-4')}>
          <p className="text-muted-foreground text-sm">
            A setup is an engine version on the machine it runs on, with its threads and hash. Its Elo is relative to the listed setups' mean; the
            bar is the 95 % interval.
          </p>
          <div className="flex flex-wrap items-center gap-3">
            <Choice label="Variant" options={VARIANTS} chosen={variant} href={(value) => rankingsPath(value, tab)} />
            <Choice
              label="Ranking"
              options={[
                ['setups', 'Setups'],
                ['users', 'Users'],
              ]}
              chosen={tab}
              href={(value) => rankingsPath(variant, value)}
            />
          </div>
        </Card>
        {best && (
          <Highlight
            label="Best setup"
            mark={<PlaceNumber place={1} big />}
            row={best}
            value={<Rating elo={best.elo!} error={best.eloError} big />}
            sub={owner(best)}
          />
        )}
        {climber && (
          <Highlight
            label="Climber of the week"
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
            <span className="text-muted-foreground text-xs">{computedText(ranking)}</span>
          </CardHeader>
          {rows === 0 ? (
            <p className="text-muted-foreground px-4 py-4 text-sm">No rated games yet.</p>
          ) : tab === 'users' ? (
            <UsersList variant={variant} rows={ranking.users} />
          ) : (
            <SetupsList variant={variant} ranking={ranking} />
          )}
          <p className="text-muted-foreground border-t border-border px-4 py-2 text-xs">
            A setup is one engine of one client of one user, in one version, on one processor, with one setting of threads and
            hash; when any of them changes, the engine plays as another setup, and switching back continues the old one.
            Ratings come from all rated tournaments and are relative to the mean of the listed setups; a setup with fewer than{' '}
            {LISTED_GAMES} games is provisional (?).
            ▲▼ are the places gained or lost in 7 days.
            {tab === 'users' && ' Each user is listed with their best setup.'}
          </p>
        </Card>
      )}
    </div>
  );
}
