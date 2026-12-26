import { locale, t } from '@/lib/i18n';
import { Rich } from '@/components/Rich';
import { type ReactNode, useEffect, useState } from 'react';
import { HeadToHeadDialog, MatchBox, summaryText } from '@/components/HeadToHead';
import { LiveBoards } from '@/components/LiveBoards';
import { Link } from '@/components/Link';
import { PauseBadge, PauseButtons } from '@/components/Pause';
import { useCurrentSiteUpdate } from '@/components/UpdateNotice';
import { RoundProgress } from '@/components/RoundProgress';
import { SharedList, SharedLists, useStoredFlag } from '@/components/SharedList';
import { FormBoxes, MoveMark, PlaceNumber, Podium, TournamentBanner, TournamentResults } from '@/components/TournamentStory';
import { Rounds } from '@/components/TournamentParts';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { tournamentsApi, usePolled } from '@/lib/api';
import { pauseLine, waitingLines } from '@/lib/pause';
import { queueBadge, queueLine, refusalLine, startAction } from '@/lib/queue';
import { noteInWords } from '@/lib/rotation';
import { mayCreateSeries, startLine } from '@/lib/series';
import { cutoffLine } from '@/lib/update';
import { rulesText, tablebaseWarning } from '@/lib/adjudication';
import { positionsText } from '@/lib/chess960';
import { openingsText, positionsPerText } from '@/lib/openings';
import { engineDetailsText, entryParallelShort, entryParallelText, gamesRunning, maxParallelText } from '@/lib/parallel';
import { controlOf, hasTimeOdds, oddsBadge, settingsShortForm } from '@/lib/clock';
import { durationLine } from '@/lib/duration';
import { engineJoinText } from '@/lib/formSections';
import { useNow } from '@/lib/useNow';
import { crossCell, crossShare, gauntletText, inverted } from '@/lib/schedule';
import { swissCells, swissRoundsNote } from '@/lib/swiss';
import { formatElo, formatError, formatPercent } from '@/lib/elo';
import { navigate } from '@/lib/router';
import { displayNames, ownerLine, partsOf } from '@/lib/names';
import { manages, useSession } from '@/lib/session';
import { columnShown, decidingTiebreaks, formatTiebreak } from '@/lib/tiebreaks';
import {
  allowedActions,
  deleteQuestion,
  autoJoinPreview,
  autoJoinText,
  emptySlotsOf,
  fillersJoining,
  formatPoints,
  limitsText,
  userOf,
  wayIn,
  whyNotEnter,
} from '@/lib/tournamentState';
import { formOf, latestPairings, movementOf } from '@/lib/tournamentStory';
import type { EntryView, Standing, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';


/** Settings stored before F11 have no round mode: they play with available opponents. */
const roundModeText = (mode: 'round-by-round' | 'available-opponents') => t(`detail.roundMode.${mode}`);

function since(iso: string | null | undefined): string {
  if (!iso) {
    return '';
  }
  return new Date(iso).toLocaleTimeString(locale(), { hour: '2-digit', minute: '2-digit' });
}

function slotsText(listed: number, open: number): string {
  const parts = [listed > 0 ? t('detail.slots', { count: listed }) : null, open > 0 ? t('detail.openSlots', { count: open }) : null].filter(Boolean);
  return parts.length === 0 ? t('detail.noSlots') : parts.join(' + ');
}

/**
 * The settings of a tournament as a small table, one row per subject (Format, Time, Engines, Openings, Entries,
 * Watching, Owner, then one row per adjudication rule), so that they read at a glance instead of as one long line.
 */
export function Settings({ view }: { view: TournamentView }) {
  const { settings } = view;
  const row = (label: string, ...values: (string | null | undefined | false)[]) => {
    const shown = values.filter(Boolean) as string[];
    return shown.length > 0 ? { label, value: shown.join(' · ') } : null;
  };
  const rows = [
    row(
      t('detail.format'),
      gauntletText(view),
      settings.format === 'swiss' && swissRoundsNote(settings.swiss?.rounds, view.entries.filter((entry) => entry.status !== 'removed').length, view.roundsPerCycle),
      settings.format === 'swiss' && settings.seeding && t(`detail.seeding.${settings.seeding}`),
      settings.variant === 'chess960' && t('common.chess960'),
      roundModeText(settings.roundMode ?? 'available-opponents'),
      settings.rated && hasTimeOdds(settings) ? t('detail.notRatedOdds') : settings.rated ? t('detail.rated') : t('detail.notRated'),
    ),
    row(t('detail.time'), settingsShortForm(settings)),
    row(t('detail.engines'), t('detail.multiPv', { count: settings.multiPv }), settings.ponder ? t('detail.ponderOn') : t('detail.ponderOff'), maxParallelText(settings)),
    row(t('detail.openings'), settings.openings ? openingsText(settings.openings) : positionsText(settings), positionsPerText(settings)),
    row(
      t('detail.entries'),
      slotsText(settings.slots.length, settings.openSlots ?? 0),
      settings.autoJoin ? t('detail.autoJoinOn') : t('detail.autoJoinOff'),
      // whose engines auto-join adds (F41); in yolo mode there is no owner
      settings.autoJoin && view.owner != null && t('detail.autoJoinAdds', { engines: engineJoinText(settings.engineJoin) }),
    ),
    row(
      t('detail.watching'),
      t(`detail.visibility.${settings.visibility ?? 'public'}`),
      (settings.followWaitSeconds ?? 20) === 0 ? t('detail.noWait') : t('detail.waits', { seconds: settings.followWaitSeconds ?? 20 }),
    ),
    row(t('detail.owner'), view.owner),
  ].filter((entry) => entry != null);
  const rules = rulesText(settings.adjudication).map((rule) => {
    const colon = rule.indexOf(': ');
    return colon < 0 ? { label: t('detail.rule'), value: rule } : { label: rule.slice(0, colon), value: rule.slice(colon + 2) };
  });
  const { site } = useSession();
  const warning = tablebaseWarning(settings.adjudication, site?.tablebasePieces);
  const running = view.status === 'running';
  const now = useNow(30_000, running);
  const duration = durationLine(view, now);
  return (
    <>
      <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-0.5 text-xs" data-settings>
        {duration && (
          <div className="contents" data-duration>
            <dt className="text-muted-foreground">{t('detail.duration')}</dt>
            <dd className={running ? 'text-info' : undefined}>{duration}</dd>
          </div>
        )}
        {rows.map(({ label, value }) => (
          <div key={label} className="contents">
            <dt className="text-muted-foreground">{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
        {rules.map(({ label, value }) => (
          <div key={label} className="contents" data-rule>
            <dt className="text-muted-foreground">{label}</dt>
            <dd>{value}</dd>
          </div>
        ))}
      </dl>
      {warning && (
        <p className="text-warning text-xs" data-tablebase-warning>
          {warning}
        </p>
      )}
    </>
  );
}

/** A crosstable cell's tint on the tournament's page: greener the more of the points the row's entry won (no red: it means errors). */
function heat(results: string[] | null): string | undefined {
  const share = results ? crossShare(results) : null;
  return share == null ? undefined : share >= 0.75 ? 'bg-success/40' : share > 0.5 ? 'bg-success/20' : undefined;
}

/** Entries in standings order once there are standings, in entry order before; `entrant` is `<client>/<engine>`. */
export function entryRows(view: TournamentView): { entry: EntryView | null; standing: Standing | null; entrant: string }[] {
  type Row = { entry: EntryView | null; standing: Standing | null; entrant: string };
  const { standings } = view.standings;
  if (standings.length === 0) {
    return view.entries.map((entry) => ({ entry, standing: null, entrant: entry.id }));
  }
  const rows: Row[] = standings.map((standing) => ({
    entry: view.entries.find((entry) => entry.id === standing.entrant) ?? null,
    standing,
    entrant: standing.entrant,
  }));
  for (const entry of view.entries) {
    if (!standings.some((standing) => standing.entrant === entry.id)) {
      rows.push({ entry, standing: null, entrant: entry.id });
    }
  }
  return rows;
}

/**
 * Entries and standings in one list: place, the entry with connection, engine and absence or withdrawal,
 * points, Elo with its interval and LOS to the next place (F18), Sonneborn-Berger, wins, games and (where the list is wide
 * enough) the crosstable, whose cells open the head-to-head, and the entry's actions.
 */
export function EntryStandings({
  view,
  act,
  current,
  single = false,
  bare = false,
}: {
  view: TournamentView;
  act: (run: () => Promise<unknown>, confirm?: string) => void;
  current?: string;
  /** In the game page's tournament column: a list of {@link SharedLists}, without the live links (the rounds have them). */
  single?: boolean;
  /** Inside another card, below a fine line, instead of a card of its own (the start page's tournament). */
  bare?: boolean;
}) {
  const [open, setOpen] = useStoredFlag('bestnode.tournamentColumn.standings', true);
  const liveLinks = !single;
  const { account } = useSession();
  const owner = manages(account, view.owner);
  const actions = allowedActions(view.status, startingEntries(view));
  const mayLeave = (entry: EntryView) => owner || (account != null && userOf(entry.client) === account.username);
  const { crosstable } = view.standings;
  const rows = entryRows(view);
  const scored = view.standings.standings.length > 0;
  // one column per tiebreak, in the tournament's order; the one that decided between a row and the row above in the
  // normal text colour, the others muted (F38)
  const tiebreaks = (view.standings.tiebreaks ?? []).map(columnShown);
  const deciding = decidingTiebreaks(view.standings.standings, tiebreaks);
  const name = displayNames(view.entries);
  const gauntlet = view.settings.format === 'gauntlet';
  // a Swiss shows its rounds instead of the all-against-all grid, and the seeds (F36)
  const swiss = view.settings.format === 'swiss';
  const seedOf = (entrant: string) => view.entries.find((entry) => entry.id === entrant)?.seed;
  const seeded = swiss && view.entries.some((entry) => entry.seed != null);
  const swissRounds = swiss ? Math.max(view.roundsPerCycle ?? 0, ...view.games.map((game) => game.round)) : 0;
  // the columns: every entry in a round robin; in a gauntlet the challengers, whom the field's rows are scored against
  const columns = swiss ? [] : crosstable.map((row) => row.entrant);
  const resultsOf = (entrant: string, column: string): string[] | null => {
    if (!gauntlet) {
      return crosstable.find((row) => row.entrant === entrant)?.results[column] ?? [];
    }
    const challenger = crosstable.find((row) => row.entrant === column);
    if (crosstable.some((row) => row.entrant === entrant) || !challenger) {
      return null;
    }
    return inverted(challenger.results[entrant] ?? []);
  };
  // on the tournament's page: places gained with the latest round and each entry's last results (Peter 2026-12-15)
  const movement = single ? null : movementOf(view);
  const moved = movement != null && movement.moves.size > 0;
  const withForm = !single && scored;
  const width = 8 + (scored ? 1 : 0) + columns.length + (seeded ? 1 : 0) + swissRounds + (moved ? 1 : 0) + (withForm ? 1 : 0);
  const [pair, setPair] = useState<[string, string] | null>(null);
  const summary = summaryText(view.standings.summary);
  const title = (
    <div className="min-w-0">
      <h2 className="font-semibold">{scored ? t('detail.standings') : t('detail.entries')}</h2>
      {summary && <p className="text-muted-foreground text-xs">{summary}</p>}
    </div>
  );
  const controls = (
    <div className="flex items-center gap-2">
      {summary && rows.length >= 2 && (
        <Button variant="ghost" className="h-7 text-xs" title={t('detail.compareTitle')} onClick={() => setPair([rows[0].entrant, rows[1].entrant])}>
          {t('detail.compare')}
        </Button>
      )}
      <span className="text-muted-foreground text-sm">{t('detail.entryCount', { count: view.entries.filter((entry) => entry.status === 'active').length })}</span>
    </div>
  );
  const body = (
    <>
      {pair && <HeadToHeadDialog view={view} pair={pair} onPair={setPair} onClose={() => setPair(null)} name={name} />}
      {rows.length === 0 && <CardContent className="text-muted-foreground text-sm">{t('detail.noEntry')}</CardContent>}
      {rows.length > 0 && (
        // beside the board the list scrolls itself, so that the table's header can stick to its top
        <div className={single ? undefined : 'overflow-x-auto'}>
          <table className="w-full text-sm tabular-nums">
            {scored && (
              <thead className={cn('text-muted-foreground text-xs whitespace-nowrap', single && 'bg-card sticky top-0 z-10')}>
                <tr className="border-b border-border">
                  <th className="px-3 py-1 text-left">#</th>
                  {moved && (
                    <th className="px-1 py-1 text-center" title={t('detail.movedTitle', { round: movement.round })}>
                      ±
                    </th>
                  )}
                  {seeded && (
                    <th className="px-1 py-1 text-right" title={t('detail.seedTitle')}>
                      {t('detail.seed')}
                    </th>
                  )}
                  <th className="px-2 py-1 text-left">{t('detail.entry')}</th>
                  <th className="px-2 py-1 text-right">{t('detail.points')}</th>
                  <th className="hidden px-2 py-1 text-right @xl:table-cell" title={t('detail.eloTitle')}>
                    {t('detail.elo')}
                  </th>
                  <th className="hidden px-2 py-1 text-right @xl:table-cell" title={t('detail.losTitle')}>
                    {t('detail.los')}
                  </th>
                  {tiebreaks.map((tiebreak, index) => (
                    <th
                      key={tiebreak.key}
                      className={cn('px-2 py-1 text-right', index > 0 && 'hidden @xl:table-cell')}
                      title={tiebreak.name}
                    >
                      {tiebreak.label}
                    </th>
                  ))}
                  <th className="px-2 py-1 text-right">{t('detail.games')}</th>
                  <th className="hidden px-2 py-1 text-right @xl:table-cell" title={t('detail.percentTitle')}>
                    %
                  </th>
                  {withForm && (
                    <th className="hidden px-2 py-1 text-left @xl:table-cell" title={t('detail.formTitle')}>
                      {t('detail.form')}
                    </th>
                  )}
                  {columns.map((column, index) => (
                    <th key={column} className="hidden px-2 py-1 text-center @3xl:table-cell" title={column}>
                      {gauntlet ? name(column) : index + 1}
                    </th>
                  ))}
                  {Array.from({ length: swissRounds }, (_, index) => (
                    <th key={`r${index + 1}`} className="hidden px-2 py-1 text-center @3xl:table-cell" title={t('detail.roundColumnTitle', { round: index + 1 })}>
                      {t('detail.roundColumn', { round: index + 1 })}
                    </th>
                  ))}
                  {!single && <th className="hidden @xl:table-cell" />}
                </tr>
              </thead>
            )}
            <tbody>
              {rows.map(({ entry, standing, entrant }, at) => {
                const playing = view.games.find(
                  (game) => game.status === 'playing' && game.gameId && (game.white === entrant || game.black === entrant),
                );
                const buttons = (
                  <>
                    {entry && actions.includes('remove') && mayLeave(entry) && (
                      <Button variant="ghost" onClick={() => act(() => tournamentsApi.leave(view.id, entry))}>
                        {t('detail.remove')}
                      </Button>
                    )}
                    {entry && actions.includes('withdraw') && entry.status === 'active' && mayLeave(entry) && (
                      <Button
                        variant="ghost"
                        onClick={() =>
                          act(() => tournamentsApi.leave(view.id, entry), t('detail.withdrawQuestion', { entry: entry.id }))
                        }
                      >
                        {t('detail.withdraw')}
                      </Button>
                    )}
                  </>
                );
                const group = standing?.group;
                const heading =
                  gauntlet && scored && group && rows[at - 1]?.standing?.group !== group ? (
                    <tr key={`group-${group}`} className="border-b border-border bg-muted/50">
                      <td colSpan={width} className="text-muted-foreground px-3 py-1 text-xs font-semibold">
                        {group === 'challenger' ? t('detail.challengers') : t('detail.field')}
                      </td>
                    </tr>
                  ) : null;
                return [
                  heading,
                  <tr key={entrant} className={cn('border-b border-border last:border-0', playing && playing.gameId === current && 'bg-primary/10')}>
                    <td className="px-3 py-1.5 align-top whitespace-nowrap">
                      {standing && !single ? (
                        <PlaceNumber place={standing.place} shared={standing.shared} />
                      ) : standing ? (
                        standing.shared ? `${standing.place}=` : standing.place
                      ) : (
                        entry?.number ?? ''
                      )}
                    </td>
                    {moved && <td className="px-1 py-1.5 text-center align-top whitespace-nowrap">{standing && <MoveMark move={movement.moves.get(entrant)} round={movement.round} />}</td>}
                    {seeded && scored && <td className="text-muted-foreground px-1 py-1.5 text-right align-top">{entry?.seed ?? ''}</td>}
                    {/* on narrow screens it takes the room left and cuts a long name (max-w-0 lets the cell shrink below its text) */}
                    <td className="w-full max-w-0 min-w-32 px-2 py-1.5 @3xl:max-w-none">
                      <div className="flex min-w-0 items-center gap-2">
                        <span
                          className={`h-2 w-2 shrink-0 rounded-full ${entry?.connected ? 'bg-success' : 'bg-muted-foreground'}`}
                          title={entry?.connected ? t('detail.connected') : t('detail.notConnected')}
                        />
                        <span className={cn('min-w-0 truncate font-medium', standing?.withdrawn && 'text-muted-foreground line-through')} title={entry?.engineIdName ? `UCI: ${entry.engineIdName}` : undefined}>
                          {name(entrant)}
                        </span>
                        {oddsBadge(controlOf(view.settings), view.settings.timeOdds?.[entrant]) && (
                          <span className="text-muted-foreground shrink-0 text-xs tabular-nums" title={t('detail.oddsTitle')} data-odds>
                            {oddsBadge(controlOf(view.settings), view.settings.timeOdds?.[entrant])}
                          </span>
                        )}
                        {entry?.auto && (
                          <span
                            className="rounded border border-border px-1 text-[10px] font-semibold text-muted-foreground uppercase"
                            title={t('detail.autoTitle')}
                            data-auto
                          >
                            {t('detail.auto')}
                          </span>
                        )}
                        {playing && liveLinks && (
                          <Link
                            href={`/games/${encodeURIComponent(playing.gameId!)}`}
                            className="shrink-0 rounded bg-info-strong px-1.5 text-[10px] font-semibold text-info-foreground uppercase"
                          >
                            {t('rounds.live')}
                          </Link>
                        )}
                      </div>
                      {(() => {
                        const running = gamesRunning(view.games, entrant);
                        const owner = ownerLine(entry?.client ?? partsOf(entrant).client);
                        const parallel = entryParallelText(entry, running);
                        const away = entry?.absentSince ? t('detail.awaySince', { time: since(entry.absentSince) }) : null;
                        const withdrawn =
                          entry?.status === 'withdrawn'
                            ? entry.withdrawnReason
                              ? t('detail.withdrawnBecause', { reason: entry.withdrawnReason })
                              : t('detail.withdrawn')
                            : null;
                        // beside the board the line stays one line: shorter words, cut with an ellipsis, all of it on hover
                        const shown = single ? entryParallelShort(entry, running) : parallel;
                        return (
                          <div
                            className={cn('text-muted-foreground text-xs', single ? 'truncate' : 'wrap-anywhere')}
                            title={single ? [owner, parallel, away, withdrawn].filter(Boolean).join(' · ') : undefined}
                          >
                            {owner}
                            {shown && <span className="ml-2">{shown}</span>}
                            {away && <span className="ml-2 text-warning">{away}</span>}
                            {withdrawn && <span className="ml-2 text-danger">{withdrawn}</span>}
                          </div>
                        );
                      })()}
                      {!single && <div className="-ml-3 @xl:hidden [&_button]:h-7 [&_button]:text-xs">{buttons}</div>}
                    </td>
                    {scored && (
                      <>
                        <td className="px-2 py-1.5 text-right align-top font-semibold">{standing ? formatPoints(standing.points) : ''}</td>
                        <td className="hidden px-2 py-1.5 text-right align-top whitespace-nowrap @xl:table-cell">
                          {standing?.elo != null && standing.eloError != null && (
                            <>
                              {formatElo(standing.elo)} <span className="text-muted-foreground">{formatError(standing.eloError)}</span>
                            </>
                          )}
                        </td>
                        <td className="hidden px-2 py-1.5 text-right align-top whitespace-nowrap @xl:table-cell">
                          {standing?.losNext != null ? formatPercent(standing.losNext) : ''}
                        </td>
                        {tiebreaks.map((tiebreak, index) => (
                          <td
                            key={tiebreak.key}
                            className={cn(
                              'px-2 py-1.5 text-right align-top',
                              index > 0 && 'hidden @xl:table-cell',
                              standing && deciding[at] !== index && 'text-muted-foreground',
                            )}
                          >
                            {standing ? formatTiebreak(standing.tiebreaks?.[index]) : ''}
                          </td>
                        ))}
                        <td className="px-2 py-1.5 text-right align-top">{standing?.played ?? ''}</td>
                        <td className="hidden px-2 py-1.5 text-right align-top @xl:table-cell">
                          {standing && standing.played > 0 ? `${Math.round(standing.percentage ?? 0)}%` : ''}
                        </td>
                        {withForm && (
                          <td className="hidden px-2 py-1.5 align-top @xl:table-cell">
                            <FormBoxes form={formOf(view, entrant)} />
                          </td>
                        )}
                        {columns.map((column) => {
                          const results = column === entrant ? null : resultsOf(entrant, column);
                          const cell = results && results.length > 0 ? crossCell(results) : null;
                          return (
                            <td key={column} className="hidden px-2 py-1.5 text-center align-top whitespace-nowrap @3xl:table-cell">
                              {column === entrant ? (
                                <span className="text-muted-foreground">×</span>
                              ) : cell ? (
                                <button
                                  type="button"
                                  className={cn('rounded px-1 hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring', !single && heat(results))}
                                  title={t('detail.headToHead', { a: name(entrant), b: name(column) })}
                                  onClick={() => setPair([entrant, column])}
                                >
                                  {cell.text}
                                  {cell.detail && <div className="text-xs text-muted-foreground">{cell.detail}</div>}
                                </button>
                              ) : null}
                            </td>
                          );
                        })}
                        {swissRounds > 0 &&
                          (() => {
                            const cells = swissCells(view.games, entrant, seedOf);
                            return Array.from({ length: swissRounds }, (_, index) => {
                              const cell = cells.find((each) => each.round === index + 1);
                              return (
                                <td key={`r${index + 1}`} className="hidden px-2 py-1.5 text-center align-top whitespace-nowrap @3xl:table-cell" data-swiss-round>
                                  {cell?.opponent ? (
                                    <button
                                      type="button"
                                      className={cn('rounded px-1 hover:bg-muted focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring', cell.open && 'text-info')}
                                      title={t(cell.open ? 'detail.swissRoundOpen' : 'detail.swissRound', { round: cell.round, a: name(entrant), b: name(cell.opponent) })}
                                      onClick={() => setPair([entrant, cell.opponent!])}
                                    >
                                      {cell.text}
                                      {cell.score && <div className="text-xs text-muted-foreground">{cell.score}</div>}
                                    </button>
                                  ) : cell ? (
                                    <span title={t('detail.swissBye', { round: cell.round })}>
                                      {cell.text}
                                      {cell.score && <div className="text-xs text-muted-foreground">{cell.score}</div>}
                                    </span>
                                  ) : null}
                                </td>
                              );
                            });
                          })()}
                      </>
                    )}
                    {!single && <td className="hidden px-2 py-1 text-right align-top @xl:table-cell">{buttons}</td>}
                  </tr>,
                ];
              })}
            </tbody>
          </table>
        </div>
      )}
    </>
  );
  if (single) {
    return (
      <SharedList title={title} name="the standings" controls={controls} open={open} onOpen={setOpen} scrollKey={`${view.id}.standings`} className="@container">
        {body}
      </SharedList>
    );
  }
  const header = (
    <CardHeader className="flex-wrap">
      {title}
      {controls}
    </CardHeader>
  );
  if (bare) {
    return (
      <div className="@container border-t border-border" data-standings-bare>
        {header}
        {body}
      </div>
    );
  }
  return (
    <Card className="@container">
      {header}
      {body}
    </Card>
  );
}

/**
 * The signed-in user's own engines, each with Enter (a slot of theirs or an open slot), Join as filler (F30) or Ask, or
 * why not.
 */
function Enter({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>) => void }) {
  const { account } = useSession();
  const { data: clients } = usePolled(tournamentsApi.clients, 5_000, [view.id, account?.username]);
  const way = wayIn(view, account);
  const asked = (client: string, engine: string) =>
    view.requests.some((request) => request.client === client && request.engine === engine);
  const offered = (client: string, engine: string) =>
    (view.fillers ?? []).some((filler) => filler.client === client && filler.engine === engine);
  const candidates = (clients ?? [])
    .map((client) => ({
      client,
      engines: client.engines.filter((engine) => !view.entries.some((entry) => entry.id === `${client.name}/${engine.name}`)),
    }))
    .filter(({ client, engines }) => engines.length > 0 || client.engines.length === 0);
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">
          {way.kind === 'ask' ? t('enter.ask') : way.kind === 'filler' ? t('enter.filler') : t('enter.enter')}
        </h2>
        {way.kind === 'enter' && (
          <span className="text-muted-foreground text-xs">{way.slot === 'open' ? t('enter.openSlot') : t('enter.yourSlot')}</span>
        )}
      </CardHeader>
      {way.kind === 'none' && <CardContent className="text-muted-foreground text-sm">{t('enter.cannot', { reason: way.reason })}</CardContent>}
      {way.kind === 'filler' && (
        <CardContent className="text-muted-foreground text-xs">
          {t('enter.fillerText')}
        </CardContent>
      )}
      {way.kind === 'ask' && (
        <CardContent className="text-muted-foreground text-xs">
          {t('enter.askText')}
        </CardContent>
      )}
      {way.kind !== 'none' && candidates.length === 0 && (
        <CardContent className="text-muted-foreground text-sm">
          <Rich
            k="enter.noEngine"
            tags={{
              account: (text) => (
                <Link href="/account" className="underline">
                  {text}
                </Link>
              ),
              play: (text) => (
                <Link href="/play" className="underline">
                  {text}
                </Link>
              ),
            }}
          />
        </CardContent>
      )}
      {way.kind !== 'none' && (
        <div className="divide-y divide-border text-sm">
          {candidates.map(({ client, engines }) => (
            <div key={client.name} className="px-3 py-2">
              <div className="flex flex-wrap items-baseline gap-x-3">
                <span className="font-medium">{client.name}</span>
                <span className="text-muted-foreground text-xs">
                  {!client.connected ? t('enter.notConnected') : client.engines.length === 0 ? t('enter.notReported') : limitsText(client.limits)}
                </span>
              </div>
              {engines.map((engine) => {
                const reason =
                  whyNotEnter(client, engine, view) ??
                  (asked(client.name, engine.name) ? t('enter.asked') : offered(client.name, engine.name) ? t('enter.offered') : null);
                return (
                  <div key={engine.name} className="flex flex-wrap items-center gap-x-3 gap-y-1 py-1 pl-4">
                    <span title={engine.idName ? `UCI: ${engine.idName}` : undefined}>{engine.displayName ?? engine.idName ?? engine.name}</span>
                    <span className="text-muted-foreground text-xs">{engineDetailsText(engine)}</span>
                    <span className="flex-1" />
                    {reason ? (
                      <span className="text-muted-foreground text-xs">{reason}</span>
                    ) : way.kind === 'enter' ? (
                      <Button variant="outline" onClick={() => act(() => tournamentsApi.enter(view.id, way.slot, client.name, engine.name))}>
                        {t('enter.button')}
                      </Button>
                    ) : way.kind === 'filler' ? (
                      <Button variant="outline" onClick={() => act(() => tournamentsApi.joinAsFiller(view.id, client.name, engine.name))}>
                        {t('enter.fillerButton')}
                      </Button>
                    ) : (
                      <Button variant="outline" onClick={() => act(() => tournamentsApi.request(view.id, client.name, engine.name))}>
                        {t('enter.askButton')}
                      </Button>
                    )}
                  </div>
                );
              })}
            </div>
          ))}
        </div>
      )}
    </Card>
  );
}

/** The entries a start would have now: those entered, the fillers (F30) and those auto-join would bring (F21). */
function startingEntries(view: TournamentView): number {
  return view.entries.length + fillersJoining(view) + (autoJoinPreview(view)?.joining ?? 0);
}

/** The fillers offered while registering, for everyone to see; their user, the owner and admins take them back (F30). */
function Fillers({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>) => void }) {
  const { account } = useSession();
  const owner = manages(account, view.owner);
  const fillers = view.fillers ?? [];
  if (fillers.length === 0 || view.status !== 'registering') {
    return null;
  }
  return (
    <Card data-fillers>
      <CardHeader>
        <h2 className="font-semibold">{t('fillers.title')}</h2>
        <span className="text-muted-foreground text-xs">{t('fillers.text')}</span>
      </CardHeader>
      <div className="divide-y divide-border text-sm">
        {fillers.map((filler) => (
          <div key={filler.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2">
            <span className="font-medium">{filler.displayName ?? filler.engine}</span>
            <span className="text-muted-foreground text-xs">{ownerLine(filler.client)}</span>
            <span className="flex-1" />
            {(owner || filler.user === account?.username) && (
              <Button variant="ghost" onClick={() => act(() => tournamentsApi.removeFiller(view.id, filler.id))}>
                {filler.user === account?.username ? t('fillers.takeBack') : t('fillers.remove')}
              </Button>
            )}
          </div>
        ))}
      </div>
    </Card>
  );
}

/** While registering with auto-join on: how many engines match now and which slots they would fill (F21). */
function AutoJoinCandidates({ view }: { view: TournamentView }) {
  const [open, setOpen] = useState(false);
  const preview = autoJoinPreview(view);
  if (!preview) {
    return null;
  }
  const candidates = view.autoJoinCandidates ?? [];
  return (
    <CardContent className="text-muted-foreground text-sm" data-auto-join>
      <span>{autoJoinText(preview)}</span>
      {candidates.length > 0 && (
        <button type="button" className="ml-2 text-foreground underline-offset-2 hover:underline" onClick={() => setOpen(!open)}>
          {open ? t('autoJoin.hide') : t('autoJoin.show')}
        </button>
      )}
      {open && candidates.length > 0 && (
        <ul className="mt-2 divide-y divide-border">
          {candidates.map((candidate) => (
            <li key={`${candidate.client}/${candidate.engine}`} className="flex flex-wrap gap-x-3 py-1">
              <span title={candidate.idName ? `UCI: ${candidate.idName}` : undefined}>
                {candidate.displayName ?? candidate.idName ?? candidate.engine}
              </span>
              <span className="text-muted-foreground">{ownerLine(candidate.client)}</span>
            </li>
          ))}
        </ul>
      )}
    </CardContent>
  );
}

/** The open requests: all of them with Accept and Decline for the owner, a user's own with Take back. */
function Requests({ view, act }: { view: TournamentView; act: (run: () => Promise<unknown>) => void }) {
  const { account } = useSession();
  const owner = manages(account, view.owner);
  const shown = owner ? view.requests : view.requests.filter((request) => request.user === account?.username);
  if (shown.length === 0 || view.status !== 'registering') {
    return null;
  }
  return (
    <Card>
      <CardHeader>
        <h2 className="font-semibold">{owner ? t('requests.owner') : t('requests.yours')}</h2>
        <span className="text-muted-foreground text-sm">{shown.length}</span>
      </CardHeader>
      <div className="divide-y divide-border text-sm">
        {shown.map((request) => (
          <div key={request.id} className="flex flex-wrap items-center gap-x-3 gap-y-1 px-3 py-2">
            <span className="font-medium">{request.displayName ?? request.engine}</span>
            <span className="text-muted-foreground text-xs">{ownerLine(request.client)}</span>
            <span className="flex-1" />
            {owner ? (
              <>
                <Button variant="outline" onClick={() => act(() => tournamentsApi.accept(view.id, request.id))}>
                  {t('requests.accept')}
                </Button>
                <Button variant="ghost" onClick={() => act(() => tournamentsApi.decline(view.id, request.id))}>
                  {t('requests.decline')}
                </Button>
              </>
            ) : (
              <>
                <span className="text-muted-foreground text-xs">{t('requests.pending')}</span>
                <Button variant="ghost" onClick={() => act(() => tournamentsApi.takeBack(view.id, request.id))}>
                  {t('requests.takeBack')}
                </Button>
              </>
            )}
          </div>
        ))}
      </div>
    </Card>
  );
}

/**
 * A tournament's detail view: name, settings, status and actions; entries and standings in one list; entering
 * a client while it registers; the rounds. The tournament page shows it, and the game page in its wide
 * tournament column (`single`: one column, the standings and the running rounds sharing its height, the rounds the
 * only way to another game, `current` marks the game on screen, `follow` the follow dropdown).
 */
/**
 * The series a tournament belongs to, when it starts by itself with a countdown, why its start waits, and why it was
 * cancelled before its start (F34).
 */
function StartLines({ view }: { view: TournamentView }) {
  const [now, setNow] = useState(Date.now());
  const counting = view.status === 'registering' && view.start?.startsAt != null;
  useEffect(() => {
    if (!counting) {
      return;
    }
    const timer = window.setInterval(() => setNow(Date.now()), 30_000);
    return () => window.clearInterval(timer);
  }, [counting]);
  const start = view.start;
  if (!start) {
    return null;
  }
  const line = view.status === 'registering' ? startLine(start, now) : '';
  return (
    <>
      {start.seriesId && (
        <CardContent className="text-sm" data-series-line>
          <Rich
            k="startLine.series"
            params={{ name: start.seriesName ?? t('startLine.seriesEnded') }}
            tags={{
              link: (text) => (
                <Link href={`/series/${encodeURIComponent(start.seriesId!)}`} className="underline">
                  {text}
                </Link>
              ),
            }}
          />
        </CardContent>
      )}
      {start.rotationId && (
        <CardContent className="text-sm" data-rotation-line>
          <Rich
            k="startLine.rotation"
            params={{ name: start.rotationName }}
            tags={{
              link: (text) => (
                <Link href={`/rotations/${encodeURIComponent(start.rotationId!)}`} className="underline">
                  {text}
                </Link>
              ),
            }}
          />
        </CardContent>
      )}
      {line && view.status === 'registering' && start.afterId ? (
        <CardContent className="text-muted-foreground text-sm" data-start-line>
          <Rich
            k={start.breakMinutes ? 'startLine.afterBreak' : 'startLine.after'}
            params={{ name: start.afterName, minutes: start.breakMinutes }}
            tags={{
              link: (text) => (
                <Link href={`/tournaments/${encodeURIComponent(start.afterId!)}`} className="underline">
                  {text}
                </Link>
              ),
            }}
          />
        </CardContent>
      ) : (
        line && (
          <CardContent className={cn('text-sm', start.waitingReason ? 'text-warning' : 'text-muted-foreground')} data-start-line>
            {line}
          </CardContent>
        )
      )}
      {start.note && (
        <CardContent className="text-sm text-danger" data-start-note>
          {t('startLine.cancelled', { note: noteInWords(start.note) })}
        </CardContent>
      )}
    </>
  );
}

/** Runs a tournament action, asking first when a confirmation is given; its failure is shown in the card. */
export function useAct(): [(run: () => Promise<unknown>, confirmation?: string) => void, string | null] {
  const [failure, setFailure] = useState<string | null>(null);
  const act = (run: () => Promise<unknown>, confirmation?: string) => {
    if (confirmation && !window.confirm(confirmation)) {
      return;
    }
    setFailure(null);
    run().catch((problem: Error) => setFailure(problem.message));
  };
  return [act, failure];
}

/**
 * The tournament's card: the banner (or, beside a game, the name and settings), the actions and every line about its
 * state. On the list of tournaments (`listed`) the running ones show it too, the name linking to the tournament.
 */
export function TournamentCard({
  view,
  error,
  act,
  failure,
  single = false,
  listed = false,
  follow,
}: {
  view: TournamentView;
  error?: string | null;
  act: (run: () => Promise<unknown>, confirmation?: string) => void;
  failure: string | null;
  single?: boolean;
  listed?: boolean;
  follow?: ReactNode;
}) {
  const id = view.id;
  const { account, site } = useSession();
  const siteUpdate = useCurrentSiteUpdate();
  // the polled update has every tournament's cutoff, also after the admin changed T; the view's is the snapshot's
  const updateLine = cutoffLine(siteUpdate?.cutoffs.find((cutoff) => cutoff.tournamentId === view.id)?.cutoff ?? view.cutoff, siteUpdate);
  const owner = manages(account, view.owner);
  const actions = allowedActions(view.status, startingEntries(view)).filter(
    (action) => owner || action === 'enter' || action === 'remove' || action === 'withdraw',
  );
  const invitations = account && !account.yolo && view.status === 'registering' ? emptySlotsOf(view, account.username) : [];
  // F33: an owner who runs another tournament queues this one; admins run several at once
  const starting = owner && view.status === 'registering' ? startAction(view.queue, account?.admin ?? false) : null;
  const deleting = deleteQuestion(view, owner, account?.admin ?? false);
  const queued = view.queue?.position ?? 0;
  const waitLine = queued > 0 || starting === 'queue' ? queueLine(view.queue) : '';
  const refused = owner ? refusalLine(view.queue) : '';
  const [storedOpen, setStoredOpen] = useStoredFlag('bestnode.tournament.settings', false);
  // on the list every card opens its settings by itself; the tournament's page remembers the choice
  const [listedOpen, setListedOpen] = useState(false);
  const [settingsOpen, setSettingsOpen] = listed ? [listedOpen, setListedOpen] : [storedOpen, setStoredOpen];
  const badges = (
    <>
      <span
        className={cn(
          'inline-flex h-6 shrink-0 items-center rounded-md px-2 text-xs font-semibold',
          view.status === 'running' ? 'bg-info-strong text-info-foreground' : 'bg-muted text-muted-foreground',
        )}
        data-status
      >
        {view.status}
      </span>
      {queued > 0 && (
        <span
          className="inline-flex h-6 shrink-0 items-center rounded-md bg-muted px-2 text-xs font-semibold text-muted-foreground"
          data-queued
        >
          {queueBadge(queued)}
        </span>
      )}
      {view.pause && <PauseBadge pause={view.pause} />}
    </>
  );
  return (
    <Card>
      <CardHeader className="flex-col items-stretch gap-3">
        {single ? (
          <div className="flex min-w-0 flex-col gap-2">
            <div className="flex min-w-0 flex-wrap items-center gap-2">
              <h1 className="min-w-0 truncate text-lg font-semibold" title={view.settings.name}>
                <Link href={`/tournaments/${encodeURIComponent(id)}`} className="hover:underline" data-tournament-link>
                  {view.settings.name}
                </Link>
              </h1>
              {badges}
            </div>
            <Settings view={view} />
          </div>
        ) : (
          <TournamentBanner view={view} badges={badges} settings={<Settings view={view} />} settingsOpen={settingsOpen} onSettings={setSettingsOpen} listed={listed} />
        )}
        <div className="flex flex-wrap items-center gap-2">
          {account?.admin && (view.status === 'running' || view.status === 'registering') && (
            <PauseButtons
              mode={view.pause?.mode}
              resumable={view.pause?.scope === 'tournament'}
              onPause={(mode) => act(() => tournamentsApi.pause(id, mode))}
              onResume={() => act(() => tournamentsApi.resume(id))}
            />
          )}
          {actions.includes('edit') && (
            <Button variant="outline" onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/edit`)}>
              {t('card.edit')}
            </Button>
          )}
          {account && (
            <Button variant="outline" title={t('card.cloneTitle')} onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/clone`)}>
              {t('card.clone')}
            </Button>
          )}
          {mayCreateSeries(account, site) && (
            <Button
              variant="outline"
              title={t('card.recurringTitle')}
              onClick={() => navigate(`/tournaments/${encodeURIComponent(id)}/recurring`)}
              data-make-recurring
            >
              {t('card.recurring')}
            </Button>
          )}
          {deleting && (
            <Button
              variant="outline"
              className="text-danger"
              onClick={() =>
                act(async () => {
                  await tournamentsApi.remove(id);
                  navigate('/tournaments');
                }, deleting)
              }
              data-delete
            >
              {t('card.delete')}
            </Button>
          )}
          {starting === 'start' && actions.includes('start') && (
            <Button onClick={() => act(() => tournamentsApi.start(id))}>{t('card.start')}</Button>
          )}
          {starting === 'queue' && (
            <Button onClick={() => act(() => tournamentsApi.queue(id))} data-queue>
              {t('card.queue')}
            </Button>
          )}
          {starting === 'unqueue' && (
            <Button variant="outline" onClick={() => act(() => tournamentsApi.unqueue(id))} data-unqueue>
              {t('card.unqueue')}
            </Button>
          )}
          {actions.includes('cancel') && (
            <Button
              variant="outline"
              onClick={() => act(() => tournamentsApi.cancel(id), t('card.cancelQuestion', { name: view.settings.name }))}
            >
              {t('card.cancel')}
            </Button>
          )}
          {follow}
        </div>
      </CardHeader>
      {/* on the tournament's page the banner shows the games (Peter 2026-12-15) */}
      {single && view.status !== 'registering' && view.games.length > 0 && (
        <CardContent>
          <RoundProgress view={view} />
        </CardContent>
      )}
      {updateLine && (view.status === 'running' || view.status === 'registering') && (
        <CardContent className="text-sm text-warning" data-update-cutoff>
          {updateLine}
        </CardContent>
      )}
      <StartLines view={view} />
      {waitLine && (
        <CardContent className="text-muted-foreground text-sm" data-queue-line>
          {waitLine}
        </CardContent>
      )}
      {refused && (
        <CardContent className="text-sm text-danger" data-queue-refusal>
          {refused}
        </CardContent>
      )}
      {view.pause && (
        <CardContent className="flex flex-col gap-1 text-sm text-warning" data-pause-line>
          <span>{pauseLine(view.pause)}</span>
          {view.pause.scope === 'site' && account?.admin && (
            <span className="text-muted-foreground">
              <Rich
                k="card.sitePause"
                tags={{
                  link: (text) => (
                    <Link href="/site-settings" className="underline">
                      {text}
                    </Link>
                  ),
                }}
              />
            </span>
          )}
        </CardContent>
      )}
      {(view.waiting ?? []).length > 0 && (
        <CardContent className="flex flex-col gap-1 text-sm text-warning" data-waiting>
          {waitingLines(view.waiting ?? []).map((line) => (
            <span key={line}>{line}</span>
          ))}
        </CardContent>
      )}
      {(failure || error) && (
        <CardContent className="text-sm text-danger">{failure ?? error}</CardContent>
      )}
      <AutoJoinCandidates view={view} />
      {view.status === 'registering' && startingEntries(view) < 2 && owner && (
        <CardContent className="text-muted-foreground text-sm">{t('card.twoEntries')}</CardContent>
      )}
      {invitations.length > 0 && (
        <CardContent className="flex flex-wrap items-center gap-3 bg-info-strong/10 text-sm">
          <span>
            {t('card.invites', { owner: view.owner ?? t('card.theOwner'), count: invitations.length })}
          </span>
          <Button variant="ghost" onClick={() => act(() => tournamentsApi.declineInvitation(id), t('card.declineQuestion'))}>
            {t('card.decline')}
          </Button>
        </CardContent>
      )}
    </Card>
  );
}

export function TournamentDetail({
  view,
  error,
  current,
  single = false,
  follow,
}: {
  view: TournamentView;
  error?: string | null;
  current?: string;
  single?: boolean;
  /** The game page's follow dropdown, shown in the row of the actions. */
  follow?: ReactNode;
}) {
  const [act, failure] = useAct();
  const { account } = useSession();
  const owner = manages(account, view.owner);
  const actions = allowedActions(view.status, startingEntries(view)).filter(
    (action) => owner || action === 'enter' || action === 'remove' || action === 'withdraw',
  );
  return (
    <div className={cn('flex flex-col', single ? 'shared-host gap-3' : 'gap-4')}>
      <TournamentCard view={view} error={error} act={act} failure={failure} single={single} follow={follow} />
      {!single && <Podium view={view} />}
      {!single && view.status === 'running' && <LiveBoards kind="tournament" tournament={view.id} title={t('card.runningGames')} />}
      <MatchBox view={view} name={displayNames(view.entries)} />
      {single && (
        // beside the board: standings on top, the rounds below, sharing the column's height (Peter, 2026-12-14)
        <SharedLists>
          <EntryStandings view={view} act={act} current={current} single />
          <Rounds view={view} current={current} single />
        </SharedLists>
      )}
      {!single && <EntryStandings view={view} act={act} current={current} />}
      <Fillers view={view} act={act} />
      <Requests view={view} act={act} />
      {actions.includes('enter') && account && !(owner && wayIn(view, account).kind === 'none') && <Enter view={view} act={act} />}
      {!single &&
        (latestPairings(view).length > 0 ? (
          // the latest results beside the rounds; the standings keep the full width for the crosstable
          <div className="grid items-start gap-4 xl:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]">
            <TournamentResults view={view} />
            <Rounds view={view} current={current} />
          </div>
        ) : (
          <Rounds view={view} current={current} />
        ))}
    </div>
  );
}
