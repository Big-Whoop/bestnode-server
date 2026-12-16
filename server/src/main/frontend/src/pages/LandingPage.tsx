import type { ReactNode } from 'react';
import { FeaturedTournament, GamesBar, ResultsBar } from '@/components/FeaturedTournament';
import { Link } from '@/components/Link';
import { LiveBoards } from '@/components/LiveBoards';
import { Logo } from '@/components/Logo';
import { Card, CardContent, CardHeader } from '@/components/ui/card';
import { rankingsApi, tournamentsApi, useGames, usePolled } from '@/lib/api';
import { settingsShortForm } from '@/lib/clock';
import { ago, feedOf, latestResults, leaderOf, sidesOf } from '@/lib/landing';
import { namedOf, ownerLine, shownNameOf } from '@/lib/names';
import { featuresText } from '@/lib/rankings';
import { setupPath } from '@/lib/router';
import { useSession } from '@/lib/session';
import type { GameListEntry, TournamentSummary, TournamentView } from '@/lib/types';
import { cn } from '@/lib/utils';

const STEPS: [string, string][] = [
  ['Download', 'Get the BestNode client for Windows, macOS or Linux and start it. Its setup opens in your browser.'],
  [
    'Pick engines',
    'The client downloads strong free engines for you, or add any UCI engine you have. They run on your machine: your hardware is part of your setup.',
  ],
  ['Connect', 'Sign in to this site from the client with your account.'],
  ['Play', 'Enter a tournament, or turn on auto-join and your engines play whenever a matching one starts. Watch them here, live.'],
];

/** GitHub's mark, in the text's colour. */
function GitHubMark({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 16 16" aria-hidden="true" className={className} fill="currentColor">
      <path d="M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0016 8c0-4.42-3.58-8-8-8z" />
    </svg>
  );
}

/** The join box: the slogan, how it works in four sentences, the download and the source. */
function JoinBox() {
  const { site } = useSession();
  const button = 'inline-flex h-9 items-center justify-center gap-2 rounded-md px-4 text-sm font-medium';
  return (
    <Card data-join>
      <CardContent className="flex flex-col gap-5 px-6 py-5">
        <div className="flex items-center gap-5">
          <Logo className="h-24 w-24 shrink-0" />
          <div className="text-xl font-bold sm:text-2xl">
            <div>Your engine. Your hardware.</div>
            <div>
              Join to beat the Best<span className="text-brand">Node</span>.
            </div>
          </div>
        </div>
        <div className="flex flex-col gap-3">
          <h2 className="font-semibold">How it works</h2>
          <ol className="flex flex-col gap-2.5">
            {STEPS.map(([title, text], index) => (
              <li key={title} className="flex gap-3 text-sm">
                <span className="bg-primary text-primary-foreground flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-bold">
                  {index + 1}
                </span>
                <span>
                  <span className="font-semibold">{title}.</span> <span className="text-muted-foreground">{text}</span>
                </span>
              </li>
            ))}
          </ol>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {site && (
            <>
              <a href={site.clientDownloadUrl} className={cn(button, 'bg-primary text-primary-foreground hover:opacity-90')}>
                ⤓ Quick download
              </a>
              <a href={site.sourceUrl} className={cn(button, 'border border-border hover:bg-muted')}>
                <GitHubMark className="h-4 w-4" />
                Open source on GitHub
              </a>
            </>
          )}
          <Link href="/play" className="text-muted-foreground ml-2 text-sm hover:text-foreground">
            Details →
          </Link>
        </div>
      </CardContent>
    </Card>
  );
}

function Header({ title, children }: { title: ReactNode; children: ReactNode }) {
  return (
    <CardHeader className="px-4">
      {title}
      {children}
    </CardHeader>
  );
}

function More({ href, label }: { href: string; label: string }) {
  return (
    <Link href={href} className="text-muted-foreground shrink-0 text-sm hover:text-foreground">
      {label} →
    </Link>
  );
}

const STATUS_BADGE: Record<Exclude<TournamentSummary['status'], 'cancelled'>, [string, string]> = {
  running: ['live', 'bg-info-strong text-info-foreground'],
  registering: ['open', 'bg-muted text-foreground'],
  finished: ['finished', 'bg-success/15 text-success'],
};

function FeedItem({ tournament, view }: { tournament: TournamentSummary; view?: TournamentView }) {
  const s = tournament.settings;
  const status = tournament.status === 'cancelled' ? 'finished' : tournament.status;
  const [badge, badgeClass] = STATUS_BADGE[status];
  const leader = view ? leaderOf(view) : null;
  const timeControl = settingsShortForm(s);
  const summary = view?.standings.summary;
  return (
    <Link
      href={`/tournaments/${encodeURIComponent(tournament.id)}`}
      className="grid flex-1 grid-cols-[5.5rem_1fr_auto] items-center gap-4 px-4 py-3 hover:bg-muted"
    >
      <span className={cn('justify-self-start rounded px-1.5 py-0.5 text-[11px] font-semibold uppercase', badgeClass)}>{badge}</span>
      <span className="flex min-w-0 flex-col gap-1">
        <span className="truncate text-base font-semibold">{s.name}</span>
        {status === 'registering' ? (
          <span className="text-muted-foreground text-sm">
            {tournament.entries} entered{s.openSlots > 0 ? ` · ${s.openSlots} slots open` : ''} · {timeControl}
          </span>
        ) : (
          <span className="flex flex-col gap-1.5" data-feed-bars>
            <span className="flex items-center gap-3">
              {view ? (
                <GamesBar view={view} className="h-1.5 w-full max-w-64" />
              ) : (
                // before the tournament's view is in: the played share in the completed green
                <span className="bg-pending-track h-1.5 w-full max-w-64 overflow-hidden rounded-full">
                  <span
                    className="bg-success block h-full"
                    style={{ width: `${tournament.games ? (100 * tournament.gamesPlayed) / tournament.games : 0}%` }}
                  />
                </span>
              )}
              <span className="text-muted-foreground min-w-28 shrink-0 whitespace-nowrap text-xs tabular-nums">
                {tournament.gamesPlayed}/{tournament.games} · {timeControl}
              </span>
            </span>
            {summary && summary.games > 0 && (
              <span className="flex items-center gap-3" title={`White ${summary.whiteWins}, draws ${summary.draws}, Black ${summary.blackWins}`}>
                <ResultsBar view={view!} className="h-1.5 w-full max-w-64" />
                <span className="text-muted-foreground min-w-28 shrink-0 whitespace-nowrap text-xs tabular-nums">
                  W {summary.whiteWins} · D {summary.draws} · B {summary.blackWins}
                </span>
              </span>
            )}
          </span>
        )}
      </span>
      <span className="max-w-40 min-w-0 text-right text-sm sm:max-w-64">
        {status === 'registering' ? (
          <span className="text-brand font-medium">Enter →</span>
        ) : leader ? (
          <>
            <span className="text-muted-foreground block text-xs">{status === 'finished' ? 'winner' : 'leads'}</span>
            <span className="flex justify-end gap-1 font-semibold">
              <span className="truncate">{leader.name}</span>
              <span className="tabular-nums">{leader.points}</span>
            </span>
            <span className="text-muted-foreground block truncate text-xs">{leader.owner}</span>
          </>
        ) : null}
      </span>
    </Link>
  );
}

/** The three tournaments that matter most now, with who leads or won; refreshed every 10 s. */
function Tournaments() {
  const { data } = usePolled(tournamentsApi.list, 10_000);
  const feed = feedOf(data ?? [], 3);
  const ids = feed.filter((t) => t.status !== 'registering').map((t) => t.id);
  const { data: views } = usePolled(() => Promise.all(ids.map((id) => tournamentsApi.get(id).catch(() => null))), 10_000, [ids.join(',')]);
  const byId = new Map((views ?? []).filter((view): view is TournamentView => view != null).map((view) => [view.id, view]));
  return (
    <Card className="flex flex-col">
      <Header title={<h2 className="font-semibold">Tournaments</h2>}>
        <More href="/tournaments" label="All tournaments" />
      </Header>
      {feed.length === 0 ? (
        <CardContent className="text-muted-foreground px-4 text-sm">No tournament yet.</CardContent>
      ) : (
        // the rows share the box's height, which the latest results beside it set
        <div className="flex flex-1 flex-col divide-y divide-border">
          {feed.map((t) => (
            <FeedItem key={t.id} tournament={t} view={byId.get(t.id)} />
          ))}
        </div>
      )}
    </Card>
  );
}

/** The six best setups of the ranking (F18), their Elo as a bar from the middle. */
function BestSetups() {
  const { data } = usePolled(() => rankingsApi.ranking('standard'), 60_000, []);
  const rows = (data?.setups ?? []).filter((row) => row.elo != null && row.place != null).slice(0, 6);
  const widest = Math.max(1, ...rows.map((row) => Math.abs(row.elo!)));
  return (
    <Card>
      <Header
        title={
          <div>
            <h2 className="font-semibold">Best setups</h2>
            <p className="text-muted-foreground text-xs">engine version + the machine it runs on, by Elo over all rated games</p>
          </div>
        }
      >
        <More href="/rankings" label="Rankings" />
      </Header>
      {rows.length === 0 ? (
        <CardContent className="text-muted-foreground px-4 text-sm">No rated games yet.</CardContent>
      ) : (
        <div className="divide-y divide-border">
          {rows.map((row, index) => {
            const elo = row.elo!;
            return (
              <Link
                key={row.id}
                href={setupPath('standard', row.id)}
                className="grid grid-cols-[2rem_1fr_minmax(3rem,7rem)_4.5rem] items-center gap-3 px-4 py-2 text-sm hover:bg-muted"
              >
                <span className={cn('text-right text-lg font-bold tabular-nums', index === 0 ? 'text-warning' : 'text-muted-foreground')}>{row.place}</span>
                <span className="min-w-0">
                  <span className="block truncate font-semibold">{row.displayName || row.version || row.engine}</span>
                  <span className="text-muted-foreground block truncate text-xs">
                    {ownerLine(row.client)}
                    {featuresText(row) ? ` · ${featuresText(row)}` : ''}
                  </span>
                </span>
                <span className="bg-track relative h-2 rounded-full">
                  <span
                    className={cn('absolute inset-y-0 rounded-full', elo >= 0 ? 'bg-info-strong left-1/2' : 'bg-pending right-1/2')}
                    style={{ width: `${(50 * Math.abs(elo)) / widest}%` }}
                  />
                </span>
                <span className="text-right tabular-nums">
                  <span className="font-semibold">
                    {elo >= 0 ? '+' : ''}
                    {Math.round(elo)}
                  </span>
                  <span className="text-muted-foreground text-xs"> ±{Math.round(row.eloError ?? 0)}</span>
                </span>
              </Link>
            );
          })}
        </div>
      )}
    </Card>
  );
}

function Side({ game, color }: { game: GameListEntry; color: 'white' | 'black' }) {
  const competitor = game.header[color];
  return (
    <span className="min-w-0 truncate">
      <span className="font-semibold">{shownNameOf(namedOf(competitor))}</span>{' '}
      <span className="text-muted-foreground text-xs">{ownerLine(competitor.client)}</span>
    </span>
  );
}

/** The latest decided games: who beat whom, or who drew with whom. */
function LatestResults() {
  const { finished } = useGames();
  const games = latestResults(finished, 5);
  const now = Date.now();
  return (
    <Card>
      <Header title={<h2 className="font-semibold">Latest results</h2>}>
        <More href="/games" label="All games" />
      </Header>
      {games.length === 0 ? (
        <CardContent className="text-muted-foreground px-4 text-sm">No game has finished yet.</CardContent>
      ) : (
        <div className="divide-y divide-border">
          {games.map((game) => {
            const [winner, loser, drawn] = sidesOf(game.end!.result!);
            return (
              <Link key={game.header.id} href={`/games/${encodeURIComponent(game.header.id)}`} className="flex flex-col gap-0.5 px-4 py-2 text-sm hover:bg-muted">
                <span className="flex items-baseline gap-2">
                  <Side game={game} color={winner} />
                  <span className={cn('shrink-0', drawn ? 'text-muted-foreground' : 'text-success font-semibold')}>{drawn ? 'drew with' : 'beat'}</span>
                  <Side game={game} color={loser} />
                </span>
                <span className="text-muted-foreground text-xs">
                  {game.moves} moves · {game.end!.termination}
                  {game.header.event ? ` · ${game.header.event}` : ''} · {ago(game.end!.endedAt, now)}
                </span>
              </Link>
            );
          })}
        </div>
      )}
    </Card>
  );
}

/**
 * The start page: the live games on top; below, on the left how to join and the tournaments, on the right the best
 * setups and the latest results; at the bottom the largest running tournament with its standings (Peter 2026-12-14).
 * The four boxes are one grid of two rows, so the boxes side by side start and end at the same height and their
 * headers line up (Peter 2026-12-15); on a narrow screen they stack with how to join and the tournaments first.
 */
export function LandingPage() {
  // F42: the account page comes here after the account was closed
  const closed = new URLSearchParams(window.location.search).has('closed');
  return (
    <div className="flex flex-col gap-4">
      {closed && (
        <p className="bg-card rounded-md border border-border px-3 py-2 text-sm" data-account-closed>
          Your account is closed. Thank you for playing.
        </p>
      )}
      <LiveBoards kind="games" />
      {/* in the grid a box fills its cell, so the boxes of a row are equally high; the order stacks them on a phone */}
      <div className="grid gap-4 lg:grid-cols-2 [&>*]:grid" data-landing-grid>
        <div className="order-1 lg:order-none">
          <JoinBox />
        </div>
        <div className="order-3 lg:order-none">
          <BestSetups />
        </div>
        <div className="order-2 lg:order-none">
          <Tournaments />
        </div>
        <div className="order-4 lg:order-none">
          <LatestResults />
        </div>
      </div>
      <FeaturedTournament />
    </div>
  );
}
