import { useEffect, useMemo } from 'react';
import { Problem } from '@/components/Form';
import { Link } from '@/components/Link';
import { RatingHistory } from '@/components/RatingHistory';
import { PlaceNumber } from '@/components/TournamentStory';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { rankingsApi, usePolled } from '@/lib/api';
import { dayText, featuresText, idNameMarks, ordinal, pointsText, ratingText } from '@/lib/rankings';
import { rankingsPath, setupPath } from '@/lib/router';
import { ownerLine, partsOf } from '@/lib/names';
import type { PeriodPlace, SetupView, Variant } from '@/lib/types';

/**
 * One setup in a ranking (F18): its rating and place, what makes it (F46: version, threads, hash, processor), the daily
 * rating with its interval, the names it played under, its rated tournaments and the engine's other setups. `setup` is
 * its id, or `<user>/<client>/<engine>` from a link before F46, which shows the engine's setup that played last and
 * puts its id in the address. Its places in the current month, season and year and its podiums in finished ones (F51).
 */
export function RankedSetupPage({ variant, setup }: { variant: Variant; setup: string }) {
  const { data: view, error } = usePolled(() => rankingsApi.setup(variant, setup), 60_000, [variant, setup]);
  const marks = useMemo(() => (view ? idNameMarks(view) : []), [view]);
  const row = view?.setup;
  const engine = row?.setup ?? (setup.includes('/') ? setup : undefined);
  useEffect(() => {
    if (row && setup.includes('/')) {
      window.history.replaceState(null, '', setupPath(variant, row.id));
    }
  }, [row, setup, variant]);
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-wrap items-baseline gap-x-3 gap-y-1">
        <Link href={rankingsPath(variant)} className="text-muted-foreground text-sm hover:text-foreground">
          ← Rankings {variant === 'chess960' ? '(Chess960)' : ''}
        </Link>
        <h1 className="min-w-0 truncate text-xl font-semibold" title={engine ? `key ${engine}` : undefined}>
          {setupName(view, engine)}
        </h1>
        {engine && <span className="text-muted-foreground text-sm">{ownerLine(partsOf(engine).client)}</span>}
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
                  {row.version && (
                    <span>
                      <span className="text-muted-foreground">Version </span>
                      {row.version}
                    </span>
                  )}
                  <span>
                    <span className="text-muted-foreground">Threads </span>
                    {row.threads ?? '—'}
                  </span>
                  <span>
                    <span className="text-muted-foreground">Hash </span>
                    {row.hashMb != null ? `${row.hashMb} MB` : '—'}
                  </span>
                  <span>
                    <span className="text-muted-foreground">Processor </span>
                    {row.processor ?? 'unknown'}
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
                <span className="text-muted-foreground">No rated game in this variant.</span>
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
                <h2 className="font-semibold">Names</h2>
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
          {((view.current?.length ?? 0) > 0 || (view.podiums?.length ?? 0) > 0) && (
            <Card data-periods>
              <CardHeader>
                <h2 className="font-semibold">Periods</h2>
                <span className="text-muted-foreground text-xs">each month, season and year is ranked over its own games</span>
              </CardHeader>
              <table className="w-full text-sm tabular-nums">
                <tbody>
                  {(view.current ?? []).map((place) => (
                    <PeriodRow key={`now/${place.kind}`} variant={variant} place={place} running />
                  ))}
                  {(view.podiums ?? []).map((place) => (
                    <PeriodRow key={`${place.kind}/${place.key}`} variant={variant} place={place} />
                  ))}
                </tbody>
              </table>
            </Card>
          )}
          {(view.otherSetups?.length ?? 0) > 0 && (
            <Card>
              <CardHeader>
                <h2 className="font-semibold">Other setups of this engine</h2>
                <span className="text-muted-foreground text-xs">another version, processor, threads or hash</span>
              </CardHeader>
              <table className="w-full text-sm tabular-nums" data-other-setups>
                <tbody>
                  {view.otherSetups!.map((other) => (
                    <tr key={other.id} className="border-b border-border last:border-0">
                      <td className="w-full max-w-0 px-3 py-1.5">
                        <Link href={setupPath(variant, other.id)} className="block truncate hover:underline" title={featuresText(other, false)}>
                          {featuresText(other) || `Setup ${other.id}`}
                        </Link>
                      </td>
                      <td className="px-2 py-1.5 text-right whitespace-nowrap">{other.connected ? ratingText(other) : '—'}</td>
                      <td className="text-muted-foreground px-3 py-1.5 text-right whitespace-nowrap">{other.games} games</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </Card>
          )}
        </>
      )}
    </div>
  );
}

/** A setup's place in a period, linked to that period's ranking (F51): `1st December 2026`, or its place this month. */
function PeriodRow({ variant, place, running }: { variant: Variant; place: PeriodPlace; running?: boolean }) {
  return (
    <tr className="border-b border-border last:border-0">
      <td className="w-8 px-3 py-1.5 text-right">
        {place.place != null && !place.provisional ? <PlaceNumber place={place.place} /> : <span className="text-muted-foreground">{place.place ?? '–'}</span>}
      </td>
      <td className="w-full max-w-0 px-2 py-1.5">
        <Link href={rankingsPath(variant, 'setups', place.kind, place.key)} className="block truncate hover:underline">
          {running ? `${place.label}, running` : `${ordinal(place.place!)} ${place.label}`}
        </Link>
      </td>
      <td className="px-2 py-1.5 text-right whitespace-nowrap">{place.elo != null ? ratingText(place) : '—'}</td>
      <td className="text-muted-foreground px-3 py-1.5 text-right whitespace-nowrap">{place.games} games</td>
    </tr>
  );
}

/** The name a setup is shown under (F23): that of its last game, else its key's engine part. */
function setupName(view: SetupView | null | undefined, engine: string | undefined): string {
  const last = view?.idNames.length ? [...view.idNames].sort((a, b) => a.last.localeCompare(b.last)).at(-1) : undefined;
  return view?.setup?.displayName ?? last?.displayName ?? last?.idName ?? (engine ? partsOf(engine).engine : 'Setup');
}
