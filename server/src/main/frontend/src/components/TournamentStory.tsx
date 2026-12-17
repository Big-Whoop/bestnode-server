// The tournament page's lively parts (Peter 2026-12-15, proposal "Arena"): the banner, the podium, the entries' form
import { terminationText } from '@/lib/gameState';
// and place changes, and the latest results. Only the palette's theme tokens.
import { t } from '@/lib/i18n';
import type { ReactNode } from 'react';
import { Chip, chipsOf, GamesBar, ResultsBar } from '@/components/FeaturedTournament';
import { roundText } from '@/components/RoundProgress';
import { Link } from '@/components/Link';
import { Card, CardHeader } from '@/components/ui/card';
import { formatElo, formatError } from '@/lib/elo';
import { leaderOf } from '@/lib/landing';
import { displayNames, ownerLine, partsOf } from '@/lib/names';
import { formOf, latestPairings, podiumOf, type FormResult } from '@/lib/tournamentStory';
import { formatPoints, playsInRounds, progressOf } from '@/lib/tournamentState';
import type { TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';
import { Rich } from '@/components/Rich';

/** A place: the first in the warning's gold, the others muted. */
export function PlaceNumber({ place, shared, big }: { place: number; shared?: boolean; big?: boolean }) {
  return (
    <span className={cn('font-bold tabular-nums', big ? 'text-3xl' : 'text-base', place === 1 ? 'text-warning' : 'text-muted-foreground')}>
      {place}
      {shared ? '=' : ''}
    </span>
  );
}

/** The last results, oldest first: a win green, a draw grey, a loss an empty box (red stays for errors). */
export function FormBoxes({ form }: { form: FormResult[] }) {
  return (
    <span className="inline-flex gap-0.5" title={form.length ? t('story.lastGames', { results: form.map((r) => t(`story.form.${r}`)).join(', ') }) : undefined} data-form>
      {form.map((result, index) => (
        <span
          key={index}
          className={cn(
            'flex h-4 w-4 items-center justify-center rounded-sm text-[9px] font-bold',
            result === 'W' && 'bg-success text-background',
            result === 'D' && 'bg-pending-track text-foreground',
            result === 'L' && 'border border-border text-muted-foreground',
          )}
        >
          {t(`story.letter.${result}`)}
        </span>
      ))}
    </span>
  );
}

/** Places gained (▲, green) or lost (▼, muted) with the latest round; a dash for none. */
export function MoveMark({ move, round }: { move: number | undefined; round: number }) {
  if (move === undefined) {
    return null;
  }
  const title = move === 0 ? t('story.noChange', { round }) : move > 0 ? t('story.up', { count: move, round }) : t('story.down', { count: -move, round });
  return (
    <span className={cn('text-xs font-semibold tabular-nums', move > 0 ? 'text-success' : 'text-muted-foreground')} title={title} data-move>
      {move === 0 ? '–' : move > 0 ? `▲${move}` : `▼${-move}`}
    </span>
  );
}

/**
 * The top of the tournament's card: the name big with its badges, the settings as chips (all of them folded below),
 * and once games run the games bar, White's and Black's results and who leads.
 */
export function TournamentBanner({
  view,
  badges,
  settings,
  settingsOpen,
  onSettings,
  listed = false,
}: {
  view: TournamentView;
  badges: ReactNode;
  settings: ReactNode;
  settingsOpen: boolean;
  onSettings: (open: boolean) => void;
  /** On the list of tournaments: no way back to it, the name links to the tournament instead. */
  listed?: boolean;
}) {
  const progress = progressOf(view);
  const { total, released } = progress;
  // the round's label only when it is played in rounds; the bar has its segments either way
  const inRounds = playsInRounds(view) && progress.rounds.length > 1;
  const done = total.completed + total.failed;
  const all = done + total.running + total.pending;
  const summary = view.standings.summary;
  const leader = leaderOf(view);
  const started = view.status !== 'registering' && all > 0;
  return (
    <div className={cn('grid gap-x-8 gap-y-3', started && 'lg:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]')} data-banner>
      <div className="flex min-w-0 flex-col gap-2">
        {listed ? (
          view.owner && <span className="text-muted-foreground text-xs">{t('story.by', { owner: view.owner })}</span>
        ) : (
          <Link href="/tournaments" className="text-muted-foreground w-fit text-xs hover:text-foreground">
            {view.owner ? t('story.backBy', { owner: view.owner }) : t('story.back')}
          </Link>
        )}
        <div className="flex min-w-0 flex-wrap items-center gap-3">
          {listed ? (
            <h2 className="min-w-0 truncate text-2xl font-bold" title={view.settings.name}>
              <Link href={`/tournaments/${encodeURIComponent(view.id)}`} className="hover:underline" data-tournament-link>
                {view.settings.name}
              </Link>
            </h2>
          ) : (
            <h1 className="min-w-0 truncate text-3xl font-bold" title={view.settings.name}>
              {view.settings.name}
            </h1>
          )}
          {badges}
        </div>
        <div className="flex flex-wrap items-center gap-1.5">
          {chipsOf(view).map((chip) => (
            <Chip key={chip}>{chip}</Chip>
          ))}
          <button type="button" className="text-muted-foreground px-1 text-xs hover:text-foreground" onClick={() => onSettings(!settingsOpen)} aria-expanded={settingsOpen}>
            {t('story.allSettings')} {settingsOpen ? '▴' : '▾'}
          </button>
        </div>
        {settingsOpen && <div className="pt-1">{settings}</div>}
      </div>
      {started && (
        <div className="flex flex-col justify-end gap-3 text-sm">
          {leader && (
            <span className="flex min-w-0 items-baseline gap-2" data-leader>
              <span className="text-muted-foreground shrink-0 text-xs">{view.status === 'finished' ? t('story.wonBy') : t('story.leads')}</span>
              <b className="truncate text-lg">{leader.name}</b>
              <span className="text-muted-foreground truncate text-xs">{leader.owner}</span>
              <span className="ml-auto shrink-0 font-semibold tabular-nums">{formatPoints(leader.points)}</span>
            </span>
          )}
          <div className="flex flex-col gap-1">
            <span className="flex justify-between tabular-nums">
              <span>
                <Rich k="featured.gamesDone" params={{ done, all }} tags={{ b: (text) => <b className="text-lg">{text}</b> }} />
              </span>
              <span className="flex gap-2">
                {inRounds && released && (
                  <span className="text-muted-foreground" data-banner-round>
                    {roundText(view, released.round)}
                  </span>
                )}
                {total.running > 0 && <span className="text-info">{t('featured.running', { count: total.running })}</span>}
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
      )}
    </div>
  );
}

/** The top three as cards, the first in the middle and raised: place, name, points, Elo and form. */
export function Podium({ view }: { view: TournamentView }) {
  const top = podiumOf(view);
  if (top.length < 3) {
    return null;
  }
  const name = displayNames(view.entries);
  const widest = Math.max(1, ...view.standings.standings.map((standing) => Math.abs(standing.elo ?? 0)));
  return (
    <div className="grid items-end gap-4 md:grid-cols-3" data-podium>
      {[top[1], top[0], top[2]].map((standing) => {
        const entry = view.entries.find((candidate) => candidate.id === standing.entrant);
        const running = view.games.filter((game) => game.status === 'playing' && (game.white === standing.entrant || game.black === standing.entrant)).length;
        return (
          <Card key={standing.entrant} className={cn('flex flex-col gap-3 px-5 py-4', standing === top[0] && 'border-warning/60 md:pb-7')}>
            <div className="flex items-center gap-4">
              <PlaceNumber place={standing.place} shared={standing.shared} big />
              <div className="min-w-0">
                <div className="truncate text-lg font-semibold">{name(standing.entrant)}</div>
                <div className="text-muted-foreground truncate text-xs">{ownerLine(entry?.client ?? partsOf(standing.entrant).client)}</div>
              </div>
              <div className="ml-auto text-right">
                <div className="text-3xl font-bold tabular-nums">{formatPoints(standing.points)}</div>
                <div className="text-muted-foreground text-xs">{t('story.of', { count: standing.played })}</div>
              </div>
            </div>
            {standing.elo != null && standing.eloError != null && (
              <div className="flex items-center gap-3">
                <EloBar elo={standing.elo} widest={widest} />
                <span className="shrink-0 tabular-nums">
                  <b>{formatElo(standing.elo)}</b> <span className="text-muted-foreground text-xs">{formatError(standing.eloError)}</span>
                </span>
              </div>
            )}
            <div className="flex items-center justify-between text-xs">
              <FormBoxes form={formOf(view, standing.entrant)} />
              {running > 0 && <span className="text-info">{t('featured.running', { count: running })}</span>}
            </div>
          </Card>
        );
      })}
    </div>
  );
}

/** Elo as a bar from the middle, as on the start page: above the field's mean the progress bars' running blue, below it grey. */
function EloBar({ elo, widest }: { elo: number; widest: number }) {
  return (
    <span className="bg-track relative block h-2 flex-1 rounded-full">
      <span
        className={cn('absolute inset-y-0 rounded-full', elo >= 0 ? 'bg-running-bar left-1/2' : 'bg-pending right-1/2')}
        style={{ width: `${(50 * Math.min(Math.abs(elo), widest)) / widest}%` }}
      />
    </span>
  );
}

/** The latest decided games of the tournament: who beat whom, or who drew with whom. */
export function TournamentResults({ view }: { view: TournamentView }) {
  const pairings = latestPairings(view, 6);
  if (pairings.length === 0) {
    return null;
  }
  const name = displayNames(view.entries);
  const owner = (entrant: string) => ownerLine(view.entries.find((entry) => entry.id === entrant)?.client ?? partsOf(entrant).client);
  return (
    <Card data-latest-results>
      <CardHeader className="px-4">
        <h2 className="font-semibold">{t('story.latest')}</h2>
      </CardHeader>
      <div className="divide-y divide-border">
        {pairings.map((pairing) => {
          const drawn = pairing.outcome === '1/2-1/2';
          const [first, second] = pairing.outcome === '0-1' ? [pairing.black!, pairing.white!] : [pairing.white!, pairing.black!];
          const side = (entrant: string) => (
            <span className="min-w-0 truncate">
              <b>{name(entrant)}</b> <span className="text-muted-foreground text-xs">{owner(entrant)}</span>
            </span>
          );
          const body = (
            <>
              <span className="flex items-baseline gap-2">
                {side(first)}
                <span className={cn('shrink-0', drawn ? 'text-muted-foreground' : 'text-success font-semibold')}>{drawn ? t('story.drewWith') : t('story.beat')}</span>
                {side(second)}
              </span>
              <span className="text-muted-foreground text-xs">
                {t('story.round', { round: pairing.round, board: pairing.board })}
                {pairing.termination ? ` · ${terminationText(pairing.termination)}` : ''}
              </span>
            </>
          );
          return pairing.gameId ? (
            <Link key={pairing.gameId} href={`/games/${encodeURIComponent(pairing.gameId)}`} className="flex flex-col gap-0.5 px-4 py-2 text-sm hover:bg-muted">
              {body}
            </Link>
          ) : (
            <div key={`${pairing.round}.${pairing.board}.${pairing.game}`} className="flex flex-col gap-0.5 px-4 py-2 text-sm">
              {body}
            </div>
          );
        })}
      </div>
    </Card>
  );
}
