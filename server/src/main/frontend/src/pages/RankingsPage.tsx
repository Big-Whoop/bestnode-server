import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { Card, CardHeader } from '@/components/ui/card';
import { rankingsApi, usePolled } from '@/lib/api';
import { dayText, LISTED_GAMES, ratingText } from '@/lib/rankings';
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

/** The window as `13 Jun 2026 – 13 Dec 2026`, and when the ranking was computed. */
export function windowText(ranking: Pick<RankingView, 'from' | 'to' | 'computedAt'>): string {
  if (!ranking.from || !ranking.to || !ranking.computedAt) {
    return 'Not computed yet';
  }
  const computed = new Date(ranking.computedAt).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });
  return `Rated games from ${dayText(ranking.from)} to ${dayText(ranking.to)} · computed ${computed}`;
}

function SetupsTable({ variant, rows }: { variant: Variant; rows: SetupRow[] }) {
  return (
    <table className="w-full text-sm tabular-nums">
      <thead className="text-muted-foreground text-xs whitespace-nowrap">
        <tr className="border-b border-border">
          <th className="px-3 py-1 text-left">#</th>
          <th className="px-2 py-1 text-left">Setup</th>
          <th className="hidden px-2 py-1 text-left md:table-cell">Machine</th>
          <th className="hidden px-2 py-1 text-left lg:table-cell">UCI name</th>
          <th className="px-2 py-1 text-right" title="Elo relative to the listed setups' mean, with its 95 % interval">
            Elo
          </th>
          <th className="px-2 py-1 text-right">Games</th>
          <th className="hidden px-3 py-1 text-right sm:table-cell">Last played</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row, index) => {
          const firstApart = !row.connected && (index === 0 || rows[index - 1].connected);
          return (
            <tr
              key={row.setup}
              data-provisional={row.provisional || undefined}
              className={cn('border-b border-border last:border-0', row.provisional && 'text-muted-foreground', firstApart && 'border-t-2')}
            >
              <td className="px-3 py-1.5">{row.place ?? ''}</td>
              <td className="max-w-0 min-w-32 px-2 py-1.5 sm:max-w-none">
                <Link href={setupPath(variant, row.setup)} className={cn('block truncate hover:underline', !row.provisional && 'font-medium')}>
                  {row.displayName ?? row.lastIdName ?? row.engine}
                </Link>
                <span className="text-muted-foreground block truncate text-xs">{ownerLine(row.client)}</span>
                <span className="text-muted-foreground block truncate text-xs md:hidden">
                  {[row.machine, row.lastIdName].filter(Boolean).join(' · ')}
                </span>
              </td>
              <td className="hidden max-w-48 truncate px-2 py-1.5 md:table-cell">{row.machine}</td>
              <td className="hidden max-w-48 truncate px-2 py-1.5 lg:table-cell">{row.lastIdName}</td>
              <td className="px-2 py-1.5 text-right whitespace-nowrap">
                {row.connected ? ratingText(row) : <span className="text-xs italic">not connected yet</span>}
              </td>
              <td className="px-2 py-1.5 text-right">{row.games}</td>
              <td className="hidden px-3 py-1.5 text-right whitespace-nowrap sm:table-cell">{dayText(row.lastPlayed)}</td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

function UsersTable({ variant, rows }: { variant: Variant; rows: UserRow[] }) {
  return (
    <table className="w-full text-sm tabular-nums">
      <thead className="text-muted-foreground text-xs">
        <tr className="border-b border-border">
          <th className="px-3 py-1 text-left">#</th>
          <th className="px-2 py-1 text-left">User</th>
          <th className="px-2 py-1 text-left">Best setup</th>
          <th className="px-3 py-1 text-right">Elo</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((row) => (
          <tr key={row.user} data-provisional={row.provisional || undefined} className={cn('border-b border-border last:border-0', row.provisional && 'text-muted-foreground')}>
            <td className="px-3 py-1.5">{row.place}</td>
            <td className={cn('px-2 py-1.5', !row.provisional && 'font-medium')}>{row.user}</td>
            <td className="max-w-0 px-2 py-1.5 sm:max-w-none">
              <Link href={setupPath(variant, row.setup)} className="block truncate hover:underline">
                {row.displayName ?? row.setup.slice(row.user.length + 1)}
              </Link>
            </td>
            <td className="px-3 py-1.5 text-right whitespace-nowrap">{ratingText(row)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/**
 * The rankings of setups and users across rated tournaments (F18), one per variant: setups listed from 20 games in
 * the last 180 days, provisional ones muted with `?`, those whose games do not reach the largest group below
 * without a rating.
 */
export function RankingsPage({ variant, tab }: { variant: Variant; tab: 'setups' | 'users' }) {
  const { data: ranking, error } = usePolled(() => rankingsApi.ranking(variant), 60_000, [variant]);
  const rows = tab === 'users' ? (ranking?.users.length ?? 0) : (ranking?.setups.length ?? 0);
  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-3">
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="text-xl font-semibold">Rankings</h1>
        <span className="flex-1" />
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
      <Problem text={error} />
      {ranking && (
        <Card>
          <CardHeader>
            <span className="text-muted-foreground text-xs">{windowText(ranking)}</span>
          </CardHeader>
          {rows === 0 ? (
            <p className="text-muted-foreground px-3 py-4 text-sm">No rated games in the last 180 days.</p>
          ) : (
            <div className="overflow-x-auto">
              {tab === 'users' ? <UsersTable variant={variant} rows={ranking.users} /> : <SetupsTable variant={variant} rows={ranking.setups} />}
            </div>
          )}
          <p className="text-muted-foreground border-t border-border px-3 py-2 text-xs">
            A setup is one engine of one client of one user. Ratings come from the rated tournaments of the last 180 days and
            are relative to the mean of the listed setups; a setup with fewer than {LISTED_GAMES} games is provisional (?).
            {tab === 'users' && ' Each user is listed with their best setup.'}
          </p>
        </Card>
      )}
    </div>
  );
}
