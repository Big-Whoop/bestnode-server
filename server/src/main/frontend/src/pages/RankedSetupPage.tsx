import { useMemo } from 'react';
import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { RatingHistory } from '@/components/RatingHistory';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { rankingsApi, usePolled } from '@/lib/api';
import { dayText, idNameMarks, pointsText, ratingText } from '@/lib/rankings';
import { rankingsPath } from '@/lib/router';
import { ownerLine, partsOf } from '@/lib/names';
import type { SetupView, Variant } from '@/lib/types';

/**
 * One setup in a ranking (F18): its rating and place, the daily rating with its interval and the points where the
 * engine's `id name` changed, the names it played with, and the rated tournaments of the window.
 */
export function RankedSetupPage({ variant, setup }: { variant: Variant; setup: string }) {
  const { data: view, error } = usePolled(() => rankingsApi.setup(variant, setup), 60_000, [variant, setup]);
  const marks = useMemo(() => (view ? idNameMarks(view) : []), [view]);
  const row = view?.setup;
  return (
    <div className="mx-auto flex max-w-5xl flex-col gap-3">
      <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
        <Link href={rankingsPath(variant)} className="text-muted-foreground text-sm hover:text-foreground">
          ← Rankings {variant === 'chess960' ? '(Chess960)' : ''}
        </Link>
        <h1 className="min-w-0 truncate text-xl font-semibold" title={`key ${setup}`}>
          {setupName(view, setup)}
        </h1>
        <span className="text-muted-foreground text-sm">{ownerLine(partsOf(setup).client)}</span>
      </div>
      <Problem text={error} />
      {view && (
        <>
          <Card>
            <CardContent className="flex flex-wrap gap-x-6 gap-y-1 text-sm tabular-nums">
              {row ? (
                <>
                  <span>
                    <span className="text-muted-foreground">Place </span>
                    {row.place ?? '—'}
                  </span>
                  <span>
                    <span className="text-muted-foreground">Elo </span>
                    {row.connected ? ratingText(row) : 'not connected yet'}
                  </span>
                  <span>
                    <span className="text-muted-foreground">Games </span>
                    {row.games} ({Math.round(row.score * 100)} %)
                  </span>
                  {row.machine && (
                    <span>
                      <span className="text-muted-foreground">Machine </span>
                      {row.machine}
                    </span>
                  )}
                  <span>
                    <span className="text-muted-foreground">Last played </span>
                    {dayText(row.lastPlayed)}
                  </span>
                </>
              ) : (
                <span className="text-muted-foreground">No rated game in the last 180 days.</span>
              )}
            </CardContent>
          </Card>
          <Card>
            <CardHeader>
              <h2 className="font-semibold">Rating</h2>
              <span className="text-muted-foreground text-xs">daily, with its 95 % interval</span>
            </CardHeader>
            <CardContent>
              {view.history.length === 0 ? (
                <p className="text-muted-foreground text-sm">No history yet: a setup gets a point each day it is listed.</p>
              ) : (
                <RatingHistory history={view.history} marks={marks} />
              )}
            </CardContent>
          </Card>
          <div className="grid gap-3 md:grid-cols-2">
            <Card>
              <CardHeader>
                <h2 className="font-semibold">Names and engine versions</h2>
              </CardHeader>
              <table className="w-full text-sm tabular-nums">
                <tbody>
                  {view.idNames.map((name) => (
                    <tr key={`${name.displayName ?? ''}\n${name.idName ?? ''}`} className="border-b border-border last:border-0">
                      <td className="px-3 py-1.5">
                        {name.displayName ?? name.idName ?? <span className="text-muted-foreground italic">no id name</span>}
                        {name.displayName && name.idName && name.displayName !== name.idName && (
                          <span className="text-muted-foreground"> · UCI {name.idName}</span>
                        )}
                      </td>
                      <td className="text-muted-foreground px-2 py-1.5 text-right whitespace-nowrap">
                        {dayText(name.first)} – {dayText(name.last)}
                      </td>
                      <td className="px-3 py-1.5 text-right">{name.games}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </Card>
            <Card>
              <CardHeader>
                <h2 className="font-semibold">Rated tournaments</h2>
              </CardHeader>
              <table className="w-full text-sm tabular-nums">
                <tbody>
                  {view.tournaments.map((tournament) => (
                    <tr key={tournament.id} className="border-b border-border last:border-0">
                      <td className="w-full max-w-0 px-3 py-1.5">
                        <Link href={`/tournaments/${encodeURIComponent(tournament.id)}`} className="block truncate hover:underline">
                          {tournament.name}
                        </Link>
                      </td>
                      <td className="px-2 py-1.5 text-right whitespace-nowrap">
                        {pointsText(tournament.points)} / {tournament.games}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {view.otherTournaments > 0 && (
                <p className="text-muted-foreground border-t border-border px-3 py-2 text-xs">
                  and {view.otherTournaments} you may not see
                </p>
              )}
            </Card>
          </div>
        </>
      )}
    </div>
  );
}

/** The name a setup is shown under (F23): that of its last game, else its key's engine part. */
function setupName(view: SetupView | null | undefined, setup: string): string {
  const last = view?.idNames.length ? [...view.idNames].sort((a, b) => a.last.localeCompare(b.last)).at(-1) : undefined;
  return view?.setup?.displayName ?? last?.displayName ?? last?.idName ?? partsOf(setup).engine;
}
